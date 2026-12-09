/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.tools.mapping.typeclass

import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.binding.internal.manifest.SchemaHash
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.generated.GraphQLGeneratedBindings
import io.micronaut.graphql.tools.internal.wiring.GraphQLSpecifiedDirectives
import io.micronaut.graphql.tools.manifest.BindingManifest
import jakarta.inject.Singleton

import java.util.function.Predicate

class TypeClassDerivationSpec extends AbstractSpec {

    static final String SPEC_NAME = "TypeClassDerivationSpec"

    static String schema(String union, String first, String second) {
        """
schema {
  query: Query
}

type Query {
  results: [$union!]!
}

union $union = $first | $second

type $first {
  title: String!
}

type $second {
  title: String!
}
"""
    }

    static String query(String first, String second) {
        "{ results { __typename ... on $first { title } ... on $second { title } } }"
    }

    void "a union whose members follow the convention needs no dictionary entry"() {
        given:
        startContext(schema('ConventionResult', 'Alpha', 'Beta'), SPEC_NAME,
                ['spec.scenario': 'convention', 'micronaut.graphql.tools.type-class-convention': '{Type}Graph'])

        when:
        def result = executeQuery(query('Alpha', 'Beta'))

        then:
        result.errors.isEmpty()
        result.data.results*.__typename == ['Alpha', 'Beta']
        result.data.results*.title == ['alpha', 'beta']
    }

    void "a union whose members declare their name needs no dictionary entry and no convention"() {
        when:
        def ordinary = queryData(schema('NamedResult', 'Gamma', 'Delta'), 'named', query('Gamma', 'Delta'))
        def indexed = queryData(schema('NamedResult', 'Gamma', 'Delta'), 'named', query('Gamma', 'Delta'), 'named')

        then:
        ordinary.data.results*.__typename == ['Gamma', 'Delta']
        ordinary.data.results*.title == ['gamma', 'delta']
        indexed.generatedBindings.any { it.startsWith('NamedResult -> union ;') }
        !indexed.selectedBindings.any { it.startsWith('NamedResult -> union ;') }
        indexed.data == ordinary.data
    }

    void "a matching generated union index preserves an ambiguous named member"() {
        given:
        String indexedSchema = schema('IndexedConflictUnion', 'ConflictAlpha', 'ConflictBeta')

        when:
        SchemaBindingException ordinary = bindingFailure(indexedSchema, 'indexed-conflict')
        SchemaBindingException indexed = bindingFailure(indexedSchema, 'indexed-conflict', 'ambiguous')

        then:
        ordinary.getCode() == BindingCode.AMBIGUOUS_TYPE_CLASS
        indexed.getCode() == BindingCode.AMBIGUOUS_TYPE_CLASS
        indexed.message == ordinary.message
        indexed.message.contains(ConflictAlphaOne.name)
        indexed.message.contains(ConflictAlphaTwo.name)
    }

    void "two classes that match one member fail the startup and name both"() {
        given:
        startContext(schema('AmbiguousResult', 'Epsilon', 'Zeta'), SPEC_NAME,
                ['spec.scenario': 'ambiguous', 'micronaut.graphql.tools.type-class-convention': '{Type}Graph'])

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.AMBIGUOUS_TYPE_CLASS
        e.cause.message.contains('Epsilon')
        e.cause.message.contains(EpsilonGraph.name)
        e.cause.message.contains(EpsilonModel.name)
    }

    void "an explicit dictionary entry overrides the convention"() {
        given:
        startContext(schema('OverrideResult', 'Eta', 'Theta'), SPEC_NAME,
                ['spec.scenario': 'override', 'micronaut.graphql.tools.type-class-convention': '{Type}Graph'])

        when:
        def result = executeQuery(query('Eta', 'Theta'))

        then:
        result.errors.isEmpty()
        result.data.results*.title == ['explicit', 'theta']
    }

    void "a convention without the placeholder fails the startup"() {
        given:
        startContext(schema('ConventionResult', 'Alpha', 'Beta'), SPEC_NAME,
                ['spec.scenario': 'convention', 'micronaut.graphql.tools.type-class-convention': 'Graph'])

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause.getCode() == BindingCode.INVALID_TYPE_CLASS_CONVENTION
    }

    void "a union whose Java type is sealed takes its members from the permitted subclasses"() {
        given:
        startContext(schema3('SealedResult', 'Iota', 'Kappa', 'Lambda'), SPEC_NAME, ['spec.scenario': 'sealed'])

        when:
        def result = executeQuery("{ results { __typename ... on Iota { title } ... on Kappa { title } ... on Lambda { title } } }")

        then:
        result.errors.isEmpty()
        result.data.results*.__typename == ['Iota', 'Kappa', 'Lambda']
        result.data.results*.title == ['iota', 'kappa', 'lambda']
    }

    void "an interface whose Java type is sealed takes its implementations from the permitted subclasses"() {
        given:
        startContext("""
schema {
  query: Query
}

type Query {
  results: [SealedNode!]!
}

interface SealedNode {
  title: String!
}

type Mu implements SealedNode {
  title: String!
}

type Nu implements SealedNode {
  title: String!
}
""", SPEC_NAME, ['spec.scenario': 'sealed-interface'])

        when:
        def result = executeQuery("{ results { __typename title } }")

        then:
        result.errors.isEmpty()
        result.data.results*.__typename == ['Mu', 'Nu']
    }

    void "an open interface that implements a sealed interface binds its implementations"() {
        given:
        startContext("""
schema {
  query: Query
}

type Query {
  results: [OpenLayerNode!]!
}

interface OpenLayerNode {
  title: String!
}

interface OpenLayerEntity implements OpenLayerNode {
  title: String!
}

type Sigma implements OpenLayerEntity & OpenLayerNode {
  title: String!
}
""", SPEC_NAME, ['spec.scenario': 'open-layer'])

        when:
        def result = executeQuery("{ results { __typename title } }")

        then:
        result.errors.isEmpty()
        result.data.results*.__typename == ['Sigma']
    }

    void "an open interface that implements a sealed interface binds when a field returns it"() {
        given:
        startContext("""
schema {
  query: Query
}

type Query {
  results: [OpenLayerEntity!]!
}

interface OpenLayerNode {
  title: String!
}

interface OpenLayerEntity implements OpenLayerNode {
  title: String!
}

type Sigma implements OpenLayerEntity & OpenLayerNode {
  title: String!
}
""", SPEC_NAME, ['spec.scenario': 'open-layer-entity'])

        when:
        def result = executeQuery("{ results { __typename title } }")

        then:
        result.errors.isEmpty()
        result.data.results*.__typename == ['Sigma']
    }

    void "a class and a contract that name the same permitted type resolve to the class"() {
        given:
        startContext("""
schema {
  query: Query
}

type Query {
  results: [OrderedNode!]!
}

interface OrderedNode {
  title: String!
}

type Upsilon implements OrderedNode {
  title: String!
  extra: String!
}
""", SPEC_NAME, ['spec.scenario': 'ordered-both'])

        when:
        def result = executeQuery("{ results { __typename title ... on Upsilon { extra } } }")

        then:
        result.errors.isEmpty()
        result.data.results*.__typename == ['Upsilon']
        result.data.results*.title == ['upsilon']
        result.data.results*.extra == ['only on the class']
    }

    void "a contract that no class names still resolves for a permitted type"() {
        given:
        startContext("""
schema {
  query: Query
}

type Query {
  results: [OrderedNode!]!
}

interface OrderedNode {
  title: String!
}

type Phi implements OrderedNode {
  title: String!
}
""", SPEC_NAME, ['spec.scenario': 'ordered-contract'])

        when:
        def result = executeQuery("{ results { __typename title } }")

        then:
        result.errors.isEmpty()
        result.data.results*.__typename == ['Phi']
        result.data.results*.title == ['phi']
    }

    void "a union whose Java type is not sealed is not derived from its subclasses"() {
        given:
        startContext(schema('OpenResult', 'Xi', 'Omicron'), SPEC_NAME, ['spec.scenario': 'open'])

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.UNION_TYPE_MAPPING_NOT_PROVIDED
        e.cause.message.contains('Xi')
    }

    void "an explicit dictionary entry keeps its class when the Java type is sealed"() {
        given:
        startContext(schema('SealedOverrideResult', 'Pi', 'Rho'), SPEC_NAME, ['spec.scenario': 'sealed-override'])

        when:
        def result = executeQuery(query('Pi', 'Rho'))

        then:
        result.errors.isEmpty()
        result.data.results*.title == ['explicit', 'rho']
    }

    static String schema3(String union, String first, String second, String third) {
        schema(union, first, second).replace("union $union = $first | $second", "union $union = $first | $second | $third") +
                "\ntype $third {\n  title: String!\n}\n"
    }

    private Map queryData(String schema, String scenario, String query, String index = null) {
        Map config = ['spec.scenario': scenario]
        if (index != null) {
            config['test.generated-bindings.index'] = index
            config['micronaut.graphql.tools.strict'] = true
        }
        startContext(schema, SPEC_NAME, config)
        try {
            assert applicationContext.getBeansOfType(GraphQLGeneratedBindings).size() == (index == null ? 0 : 1)
            def result = executeQuery(query)
            return [
                    data: result.data,
                    generatedBindings: applicationContext.getBean(BindingManifest).generatedBindingsProjection,
                    selectedBindings: applicationContext.getBean(BindingManifest).selectedGeneratedBindingsProjection
            ]
        } finally {
            applicationContext.close()
            applicationContext = null
        }
    }

    private SchemaBindingException bindingFailure(String schema, String scenario, String index = null) {
        Map config = ['spec.scenario': scenario]
        if (index != null) {
            config['test.generated-bindings.index'] = index
            config['micronaut.graphql.tools.strict'] = true
        }
        startContext(schema, SPEC_NAME, config)
        try {
            assert applicationContext.getBeansOfType(GraphQLGeneratedBindings).size() == (index == null ? 0 : 1)
            try {
                getGraphQLBean()
            } catch (BeanInstantiationException failure) {
                Throwable cause = failure
                while (!(cause instanceof SchemaBindingException) && cause.cause != null && cause.cause != cause) {
                    cause = cause.cause
                }
                assert cause instanceof SchemaBindingException
                return (SchemaBindingException) cause
            }
            throw new AssertionError('Expected schema binding to fail')
        } finally {
            applicationContext.close()
            applicationContext = null
        }
    }

    private static String schemaHash(String schema) {
        TypeDefinitionRegistry registry = new SchemaParser().parse(schema)
        return SchemaHash.sha256(registry,
                { String directive -> GraphQLSpecifiedDirectives.isProvided(directive) } as Predicate<String>)
    }

    sealed interface SealedResult permits Iota, Kappa, Lambda {
    }

    @GraphQLType
    static final class Iota implements SealedResult {
        String title = 'iota'
    }

    @GraphQLType
    static final class Kappa implements SealedResult {
        String title = 'kappa'
    }

    @GraphQLType
    static final class Lambda implements SealedResult {
        String title = 'lambda'
    }

    sealed interface SealedNode permits Mu, Nu {
        String getTitle()
    }

    @GraphQLType
    static final class Mu implements SealedNode {
        String title = 'mu'
    }

    @GraphQLType
    static final class Nu implements SealedNode {
        String title = 'nu'
    }

    interface OpenResult {
    }

    @GraphQLType
    static class Xi implements OpenResult {
        String title = 'xi'
    }

    @GraphQLType
    static class Omicron implements OpenResult {
        String title = 'omicron'
    }

    sealed interface SealedOverrideResult permits Pi, PiExplicit, Rho {
    }

    @GraphQLType
    static final class Pi implements SealedOverrideResult {
        String title = 'pi'
    }

    @GraphQLType
    static final class PiExplicit implements SealedOverrideResult {
        String title = 'explicit'
    }

    @GraphQLType
    static final class Rho implements SealedOverrideResult {
        String title = 'rho'
    }

    sealed interface OpenLayerNode permits OpenLayerEntity {
        String getTitle()
    }

    @groovy.transform.NonSealed
    interface OpenLayerEntity extends OpenLayerNode {
    }

    @GraphQLType
    static final class Sigma implements OpenLayerEntity {
        String title = 'sigma'
    }

    @Requires(property = 'spec.scenario', value = 'ordered-both')
    @Singleton
    @GraphQLRootResolver
    static class OrderedBothQuery {
        List<OrderedPermittedTypes.OrderedNode> results() {
            [new OrderedPermittedTypes.Classes.Upsilon()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'ordered-contract')
    @Singleton
    @GraphQLRootResolver
    static class OrderedContractQuery {
        List<OrderedPermittedTypes.OrderedNode> results() {
            [new OrderedPermittedTypes.PhiHandWritten()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'open-layer')
    @Singleton
    @GraphQLRootResolver
    static class OpenLayerQuery {
        List<OpenLayerNode> results() {
            [new Sigma()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'open-layer-entity')
    @Singleton
    @GraphQLRootResolver
    static class OpenLayerEntityQuery {
        List<OpenLayerEntity> results() {
            [new Sigma()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'sealed')
    @Singleton
    @GraphQLRootResolver
    static class SealedQuery {
        List<SealedResult> results() {
            [new Iota(), new Kappa(), new Lambda()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'sealed-interface')
    @Singleton
    @GraphQLRootResolver
    static class SealedInterfaceQuery {
        List<SealedNode> results() {
            [new Mu(), new Nu()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'open')
    @Singleton
    @GraphQLRootResolver
    static class OpenQuery {
        List<OpenResult> results() {
            [new Xi(), new Omicron()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'sealed-override')
    @Singleton
    @GraphQLRootResolver
    static class SealedOverrideQuery {
        List<SealedOverrideResult> results() {
            [new PiExplicit(), new Rho()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'sealed-override')
    @Factory
    static class SealedOverrideDictionary {
        @Bean
        @Singleton
        GraphQLSchemaMappingDictionaryCustomizer dictionary() {
            return { it.registerType('Pi', PiExplicit) } as GraphQLSchemaMappingDictionaryCustomizer
        }
    }

    interface ConventionResult {
    }

    interface NamedResult {
    }

    interface AmbiguousResult {
    }

    interface OverrideResult {
    }

    interface IndexedConflictResult {
    }

    @GraphQLType
    static class AlphaGraph implements ConventionResult {
        String title = 'alpha'
    }

    @GraphQLType
    static class BetaGraph implements ConventionResult {
        String title = 'beta'
    }

    @GraphQLType(name = 'Gamma')
    static class GammaModel implements NamedResult {
        String title = 'gamma'
    }

    @GraphQLType(name = 'Delta')
    static class DeltaModel implements NamedResult {
        String title = 'delta'
    }

    @GraphQLType(name = 'ConflictAlpha')
    static class ConflictAlphaOne implements IndexedConflictResult {
        String title = 'alpha-one'
    }

    @GraphQLType(name = 'ConflictAlpha')
    static class ConflictAlphaTwo implements IndexedConflictResult {
        String title = 'alpha-two'
    }

    @GraphQLType(name = 'ConflictBeta')
    static class ConflictBetaModel implements IndexedConflictResult {
        String title = 'beta'
    }

    @Introspected
    static class IndexedGammaCandidate implements NamedResult {
        String title = 'indexed gamma'
    }

    @Introspected
    static class IndexedConflictAlphaCandidate implements IndexedConflictResult {
        String title = 'indexed alpha'
    }

    @Introspected
    static class IndexedConflictBetaCandidate implements IndexedConflictResult {
        String title = 'indexed beta'
    }

    @Requires(property = 'test.generated-bindings.index', value = 'named')
    @Singleton
    static class NamedGeneratedBindings implements GraphQLGeneratedBindings {
        @Override
        String getSchemaSha256() {
            TypeClassDerivationSpec.schemaHash(TypeClassDerivationSpec.schema('NamedResult', 'Gamma', 'Delta'))
        }

        @Override
        void register(GraphQLGeneratedBindings.Registrar registrar) {
            registrar.typeResolver('NamedResult', 'union', NamedResult,
                    [Gamma: IndexedGammaCandidate, Delta: DeltaModel], 'TypeClassDerivationSpec')
        }
    }

    @Requires(property = 'test.generated-bindings.index', value = 'ambiguous')
    @Singleton
    static class AmbiguousGeneratedBindings implements GraphQLGeneratedBindings {
        @Override
        String getSchemaSha256() {
            TypeClassDerivationSpec.schemaHash(
                    TypeClassDerivationSpec.schema('IndexedConflictUnion', 'ConflictAlpha', 'ConflictBeta'))
        }

        @Override
        void register(GraphQLGeneratedBindings.Registrar registrar) {
            registrar.typeResolver('IndexedConflictUnion', 'union', IndexedConflictResult,
                    [ConflictAlpha: IndexedConflictAlphaCandidate, ConflictBeta: IndexedConflictBetaCandidate],
                    'TypeClassDerivationSpec')
        }
    }

    @GraphQLType
    static class EpsilonGraph implements AmbiguousResult {
        String title = 'epsilon'
    }

    @GraphQLType(name = 'Epsilon')
    static class EpsilonModel implements AmbiguousResult {
        String title = 'epsilon'
    }

    @GraphQLType(name = 'Zeta')
    static class ZetaModel implements AmbiguousResult {
        String title = 'zeta'
    }

    @GraphQLType
    static class EtaGraph implements OverrideResult {
        String title = 'eta'
    }

    @GraphQLType
    static class EtaExplicit implements OverrideResult {
        String title = 'explicit'
    }

    @GraphQLType
    static class ThetaGraph implements OverrideResult {
        String title = 'theta'
    }

    @Requires(property = 'spec.scenario', value = 'convention')
    @Singleton
    @GraphQLRootResolver
    static class ConventionQuery {
        List<ConventionResult> results() {
            [new AlphaGraph(), new BetaGraph()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'named')
    @Singleton
    @GraphQLRootResolver
    static class NamedQuery {
        List<NamedResult> results() {
            [new GammaModel(), new DeltaModel()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'indexed-conflict')
    @Singleton
    @GraphQLRootResolver
    static class IndexedConflictQuery {
        List<IndexedConflictResult> results() {
            [new ConflictAlphaOne(), new ConflictBetaModel()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'ambiguous')
    @Singleton
    @GraphQLRootResolver
    static class AmbiguousQuery {
        List<AmbiguousResult> results() {
            [new EpsilonGraph(), new ZetaModel()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'override')
    @Singleton
    @GraphQLRootResolver
    static class OverrideQuery {
        List<OverrideResult> results() {
            [new EtaExplicit(), new ThetaGraph()]
        }
    }

    @Requires(property = 'spec.scenario', value = 'override')
    @Factory
    static class OverrideDictionary {
        @Bean
        @Singleton
        GraphQLSchemaMappingDictionaryCustomizer dictionary() {
            return { it.registerType('Eta', EtaExplicit) } as GraphQLSchemaMappingDictionaryCustomizer
        }
    }

}
