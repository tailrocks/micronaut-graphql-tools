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
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.binding.internal.manifest.SchemaHash
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.generated.GraphQLGeneratedBindings
import io.micronaut.graphql.tools.internal.wiring.GraphQLSpecifiedDirectives
import io.micronaut.graphql.tools.manifest.BindingManifest
import jakarta.inject.Singleton

import java.util.function.Predicate

/**
 * The rows of the type-class derivation that the binding corpus cannot state: the two rows that start with a generated
 * bindings index (GraphQLGeneratedBindings bean and the projections of the manifest). The other rows are corpus cases under
 * abstract/ and startup/ (#807).
 */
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

    interface NamedResult {
    }

    interface IndexedConflictResult {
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

}
