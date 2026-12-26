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
package io.micronaut.graphql.tools.security

import graphql.ExecutionInput
import graphql.ExecutionResult
import graphql.GraphQL
import graphql.schema.FieldCoordinates
import graphql.schema.GraphQLSchema
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.security.annotation.Secured
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.rules.SecurityRule
import jakarta.annotation.security.RolesAllowed
import jakarta.inject.Singleton
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.lang.annotation.Inherited
import java.lang.annotation.Retention
import java.lang.annotation.RetentionPolicy

/**
 * A rule on the class bound to an object type guards every field of the type. The nearest rule decides alone: the one of the
 * member, then that of the resolver class, then that of the bound class.
 */
class ModelRuleSpec extends Specification {

    static final List<String> CALLERS = [null, 'MODEL', 'RESOLVER', 'MEMBER']
    static final List<String> EVERYBODY = CALLERS

    static final String SDL = '''
        type Query {
          bean: Bean classed: Classed reopened: Reopened open: OpenModel rec: Rec sub: Sub ruled: RuledImpl stereo: Stereo
          denied: DeniedModel anon: AnonModel labelled: Labelled named: Named free: Free same: SameContract bare: BareContract
          inherited: InheritingContract lenient: LenientContract unmarked: UnmarkedContract
          modelThenMember: ModelThenMember memberThenModel: MemberThenModel marked: MarkedRecord javaContract: JavaContract unlisted: JavaGetterContract equalAccessor: EqualAccessor plainAccessor: PlainAccessor
          repeated: Repeated onceStated: OnceStated onceRecord: OnceRecord openedLast: OpenedLast ownBelowOpen: OwnBelowOpen
        }
        type Mutation { login: Session strictLogin: StrictSession }
        type Bean {
          prop: String propOwn: String method: String methodOwn: String resolved: String resolvedOwn: String
          propEmpty: String methodEmpty: String resolvedEmpty: String propAnon: String methodAnon: String resolvedAnon: String
          propDeny: String
        }
        type Classed { prop: String method: String resolved: String resolvedOwn: String resolvedEmpty: String }
        type Reopened { prop: String resolved: String }
        type OpenModel { prop: String resolved: String }
        type Rec { comp: String compOwn: String compEmpty: String method: String resolved: String }
        type Sub { own: String inherited: String }
        type RuledImpl { own: String declared: String }
        type Stereo { prop: String }
        type DeniedModel { prop: String }
        type AnonModel { prop: String }
        interface Named { label: String labelOwn: String }
        type Labelled implements Named { label: String labelOwn: String prop: String }
        type Free { prop: String method: String resolved: String }
        type SameContract { prop: String method: String }
        type BareContract { prop: String }
        type InheritingContract { prop: String method: String other: String }
        type LenientContract { prop: String }
        type UnmarkedContract { method: String }
        type MarkedRecord { comp: String }
        type JavaGetterContract { prop: String }
        type EqualAccessor { prop: String }
        type PlainAccessor { prop: String }
        type Repeated { prop: String method: String open: String }
        type OnceStated { prop: String method: String }
        type OnceRecord { prop: String }
        type OpenedLast { prop: String }
        type OwnBelowOpen { prop: String }
        type JavaContract { prop: String method: String }
        type ModelThenMember { prop: String }
        type MemberThenModel { prop: String }
        type Session { token: String }
        type StrictSession { token: String! }
    '''

    @Shared @AutoCleanup ApplicationContext context

    void setupSpec() {
        context = start('ModelRuleSpec', SDL)
    }

    private static ApplicationContext start(String spec, String schema, Map<String, Object> properties = [:]) {
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry()
        registry.merge(new SchemaParser().parse(schema))
        ApplicationContext.builder(['spec.name': spec] + properties, 'test').singletons(registry).start()
    }

    private static ExecutionResult run(ApplicationContext context, String query, String role) {
        ExecutionInput.Builder input = ExecutionInput.newExecutionInput().query(query)
        if (role != null) {
            input.graphQLContext([(GraphQLSecurity.AUTHENTICATION_KEY): Authentication.build('caller', [role])])
        }
        context.getBean(GraphQL).execute(input.build())
    }

    private static String outcome(ExecutionResult result) {
        result.errors ? result.errors[0].extensions?.code ?: result.errors[0].message : 'ok'
    }

    void "#type.#field is served to #allowed"() {
        expect:
        CALLERS.collectEntries { [(it): outcome(run(context, "{ $type { $field } }", it))] } ==
                CALLERS.collectEntries { [(it): it in allowed ? 'ok' : it == null ? 'UNAUTHENTICATED' : 'FORBIDDEN'] }

        where:
        type       | field           || allowed
        'bean'     | 'prop'          || ['MODEL']
        'bean'     | 'propOwn'       || ['MEMBER']
        'bean'     | 'method'        || ['MODEL']
        'bean'     | 'methodOwn'     || ['MEMBER']
        'bean'     | 'resolved'      || ['MODEL']
        'bean'     | 'resolvedOwn'   || ['MEMBER']
        'bean'     | 'propEmpty'     || []
        'bean'     | 'methodEmpty'   || []
        'bean'     | 'resolvedEmpty' || []
        'bean'     | 'propAnon'      || EVERYBODY
        'bean'     | 'methodAnon'    || EVERYBODY
        'bean'     | 'resolvedAnon'  || EVERYBODY
        'bean'     | 'propDeny'      || []
        'classed'  | 'prop'          || ['MODEL']
        'classed'  | 'method'        || ['MODEL']
        'classed'  | 'resolved'      || ['RESOLVER']
        'classed'  | 'resolvedOwn'   || ['MEMBER']
        'classed'  | 'resolvedEmpty' || []
        'reopened' | 'prop'          || ['MODEL']
        'reopened' | 'resolved'      || EVERYBODY
        'open'     | 'prop'          || EVERYBODY
        'open'     | 'resolved'      || ['RESOLVER']
        'rec'      | 'comp'          || ['MODEL']
        'rec'      | 'compOwn'       || ['MEMBER']
        'rec'      | 'compEmpty'     || []
        'rec'      | 'method'        || ['MODEL']
        'rec'      | 'resolved'      || ['MODEL']
        'sub'      | 'own'           || ['MODEL']
        'sub'      | 'inherited'     || ['MODEL']
        'ruled'    | 'own'           || ['MODEL']
        'ruled'    | 'declared'      || ['MODEL']
        'stereo'   | 'prop'          || ['MODEL']
        'denied'   | 'prop'          || []
        'anon'     | 'prop'          || EVERYBODY
        // an interface resolver: the class bound to the object type counts, not the Java class of the interface
        'labelled' | 'label'         || ['MODEL']
        'labelled' | 'labelOwn'      || ['MEMBER']
        'labelled' | 'prop'          || ['MODEL']
        // two interfaces that each have a rule: the class metadata holds the one of the interface written last
        'modelThenMember' | 'prop'   || ['MEMBER']
        'memberThenModel' | 'prop'   || ['MODEL']
        // an interface with an open rule, written last, opens the type
        'openedLast' | 'prop'        || EVERYBODY
        // an annotation of the application on the class loses to a @Secured written on a type above it, as on a route
        'ownBelowOpen' | 'prop'      || EVERYBODY
        'marked'   | 'comp'          || ['MODEL']
        'javaContract' | 'prop'      || ['MEMBER']
        'javaContract' | 'method'    || ['MEMBER']
    }

    void "a root field has no bound class, and a type without a rule is open"() {
        expect:
        outcome(run(context, '{ free { prop method resolved } }', null)) == 'ok'
    }

    void "a field without a rule keeps the fetcher it had, a field under the rule of the class does not"() {
        given:
        GraphQLSchema schema = context.getBean(GraphQLSchema)
        def fetcher = { String type, String field ->
            schema.codeRegistry.getDataFetcher(schema.getObjectType(type), schema.getObjectType(type).getFieldDefinition(field)).class.simpleName
        }

        expect:
        fetcher('Free', 'prop') == 'MicronautPropertyDataFetcher'
        fetcher('Free', 'method') == 'MicronautExecutableMethodDataFetcher'
        fetcher('Free', 'resolved') == 'MicronautExecutableMethodDataFetcher'
        fetcher('Query', 'free') == 'MicronautExecutableMethodDataFetcher'
        fetcher('Bean', 'propAnon') == 'MicronautPropertyDataFetcher'
        fetcher('Bean', 'prop') == 'SecuredDataFetcher'
    }

    void "a mutation that returns a guarded type answers with errors on its fields, and a non-null one empties the payload"() {
        when:
        ExecutionResult nullable = run(context, 'mutation { login { token } }', null)
        ExecutionResult nonNull = run(context, 'mutation { strictLogin { token } }', null)

        then:
        outcome(nullable) == 'UNAUTHENTICATED'
        nullable.data == [login: [token: null]]
        outcome(nonNull) == 'UNAUTHENTICATED'
        nonNull.data == [strictLogin: null]
    }

    void "a contract whose implementation asks for the same or for nothing starts and is guarded: #type.#field"() {
        expect:
        outcome(run(context, "{ $type { $field } }", null)) == anonymous
        outcome(run(context, "{ $type { $field } }", role)) == 'ok'

        where:
        type        | field    | anonymous         | role
        'same'      | 'prop'   | 'UNAUTHENTICATED' | 'MODEL'
        'same'      | 'method' | 'UNAUTHENTICATED' | 'MEMBER'
        'bare'      | 'prop'   | 'UNAUTHENTICATED' | 'MODEL'
        'inherited' | 'prop'   | 'UNAUTHENTICATED' | 'MEMBER'
        'inherited' | 'method' | 'UNAUTHENTICATED' | 'MEMBER'
        'inherited' | 'other'  | 'UNAUTHENTICATED' | 'MODEL'
        'lenient'   | 'prop'   | 'ok'              | 'MODEL'
        'equalAccessor' | 'prop' | 'UNAUTHENTICATED' | 'MEMBER'
        'plainAccessor' | 'prop' | 'ok'              | 'MEMBER'
        // the implementation repeats the rule of the contract's class, and its members state none
        'repeated'  | 'prop'   | 'UNAUTHENTICATED' | 'MEMBER'
        'repeated'  | 'method' | 'UNAUTHENTICATED' | 'MEMBER'
        'repeated'  | 'open'   | 'ok'              | 'MEMBER'
        // the contract states the rule on each member, the implementation the same once on its class
        'onceStated' | 'prop'  | 'UNAUTHENTICATED' | 'MEMBER'
        'onceStated' | 'method' | 'UNAUTHENTICATED' | 'MEMBER'
        'onceRecord' | 'prop'  | 'UNAUTHENTICATED' | 'MEMBER'
        // not covered: what the introspection of the implementation does not list is not seen, here an override without
        // @GraphQLField and a getter that a record declares itself
        'unmarked'  | 'method' | 'ok'              | 'MEMBER'
        'unlisted'  | 'prop'   | 'ok'              | 'MEMBER'
    }

    void "a method with a type variable as a parameter is compared with the one that implements it"() {
        when:
        start('ModelRuleSpec.genericArgument',
                'scalar Any type Query { model: GenericArgument } type GenericArgument { method(arg: Any): String }')

        then:
        Exception failure = thrown()
        ['GenericArgumentImpl', 'GenericArgument.method', 'differs from the rule of the contract'].every { failure.message.contains(it) }
    }

    void "a primitive parameter of an implementation is compared with a type variable of the contract"() {
        when:
        start('ModelRuleSpec.primitiveArgument',
                'scalar Any type Query { model: PrimitiveArgument } type PrimitiveArgument { method(arg: Any): String }')

        then:
        Exception failure = thrown()
        ['PrimitiveArgumentImpl', 'PrimitiveArgument.method', 'The differing rule is on its method method(int)'].every {
            failure.message.contains(it)
        }
    }

    void "the message says where the differing rule stands: #spec"() {
        when:
        start(spec, "type Query { model: $type } type $type { prop: String }")

        then:
        Exception failure = thrown()
        failure.message.contains("The differing rule is on $place.")

        where:
        spec                           | type             || place
        'ModelRulePairs.AccessorMethod' | 'Pair'           || 'its method prop()'
        'ModelRulePairs.GetterClass'    | 'Pair'           || 'its property prop'
        'ModelRuleSpec.restatedRecord'  | 'RestatedRecord' || 'the class'
        'ModelRuleSpec.fromSuperclass'  | 'FromSuperclass' || 'the class'
    }

    void "#description fails the start, and the message names #named"() {
        when:
        start(spec, "type Query { model: $type } type $type { $fields }")

        then:
        Exception failure = thrown()
        named.every { failure.message.contains(it) }

        where:
        description                                               | spec                               | type            | fields                  || named
        'an unmapped annotation on the bound class'               | 'ModelRuleSpec.unmappedModel'      | 'UnmappedModel' | 'prop: String'          || ['UnmappedModel', '@RolesAllowed', 'UnmappedModel.prop']
        'an inherited unmapped annotation under a class rule'     | 'ModelRuleSpec.unmappedMember'     | 'UnmappedInheritedMember' | 'prop: String' || ['UnmappedInheritedMember', '@RolesAllowed']
        'an unmapped annotation on an implementation'             | 'ModelRuleSpec.unmappedContract'   | 'UnmappedContract' | 'prop: String'       || ['UnmappedContractImpl', 'UnmappedContract.prop']
        'an expression on the bound class'                        | 'ModelRuleSpec.expression'         | 'ExpressionModel' | 'prop: String'        || ['ExpressionModel', 'expression']
        'a rule of an implementation on the class'                | 'ModelRuleSpec.classDiffers'       | 'ClassDiffers'  | 'prop: String'          || ['ClassDiffersImpl', 'ClassDiffers.prop']
        'a rule of an implementation on a property'               | 'ModelRuleSpec.propertyDiffers'    | 'PropertyDiffers' | 'prop: String'        || ['PropertyDiffersImpl', 'PropertyDiffers.prop']
        'a rule of an implementation on a method'                 | 'ModelRuleSpec.methodDiffers'      | 'MethodDiffers' | 'method: String'        || ['MethodDiffersImpl', 'MethodDiffers.method']
        'another rule of an implementation than of the contract'  | 'ModelRuleSpec.otherRule'          | 'OtherRule'     | 'prop: String'          || ['OtherRuleImpl', 'OtherRule.prop']
        'a rule of a record component of an implementation'       | 'ModelRuleSpec.recordDiffers'      | 'JavaRecordContract' | 'prop: String'     || ['JavaRecordImpl', 'JavaRecordContract.prop']
        'a member that states the class rule where the contract differs' | 'ModelRuleSpec.statedAgain' | 'StatedAgain' | 'method: String'  || ['StatedAgainImpl', 'differs from the rule of the contract']
        'an unmapped annotation on a superclass'                  | 'ModelRuleSpec.belowSuperclass'    | 'BelowSuperclass' | 'own: String'       || ['UnmappedSuperclass', 'BelowSuperclass', '@RolesAllowed']
        'an unmapped annotation on an interface'                  | 'ModelRuleSpec.belowFace'          | 'BelowFace' | 'own: String'             || ['UnmappedFace', 'BelowFace', '@RolesAllowed']
        'an unmapped annotation above a class that inherits a rule' | 'ModelRuleSpec.belowOpen'        | 'BelowOpen' | 'own: String'             || ['UnmappedSuperclass', 'BelowOpen', '@RolesAllowed']
        'an unmapped annotation above an implementation'          | 'ModelRuleSpec.belowContract'      | 'BelowContract' | 'own: String'         || ['UnmappedSuperclass', 'BelowContractImpl', '@RolesAllowed']
        'a rule of a getter beside an accessor that the class rule covers'| 'ModelRuleSpec.maskOpen'| 'MaskOpen' | 'prop: String' || ['MaskOpenImpl', 'MaskOpen.prop']
        'a class rule beside a getter with the rule of the contract'| 'ModelRuleSpec.maskRole'  | 'MaskRole' | 'prop: String' || ['MaskRoleImpl', 'MaskRole.prop']
        'an open class rule beside a getter with the rule of the contract'| 'ModelRuleSpec.maskReverse'| 'MaskReverse' | 'prop: String' || ['MaskReverseImpl', 'MaskReverse.prop']
        'a class rule beside a rule on a setter'                  | 'ModelRuleSpec.setterRule'  | 'SetterRule' | 'prop: String' || ['SetterRuleImpl', 'SetterRule.prop']
        'a class rule beside a second getter of a boolean property'| 'ModelRuleSpec.twoGetters' | 'TwoGetters' | 'prop: Boolean' || ['TwoGettersImpl', 'TwoGetters.prop']
        'a class rule that differs, beside a record that states the contract again'| 'ModelRuleSpec.restatedRecord' | 'RestatedRecord' | 'prop: String' || ['RestatedRecordImpl', 'RestatedRecord.prop', 'State the rules on the contract', 'take the differing one off the implementation']
        'a class rule that differs, beside a getter that states the contract again'| 'ModelRuleSpec.restatedGetter' | 'RestatedGetter' | 'prop: String' || ['RestatedGetterImpl', 'RestatedGetter.prop', 'State the rules on the contract', 'take the differing one off the implementation']
        'a class rule that differs, beside a method that states the contract again'| 'ModelRuleSpec.restatedMethod' | 'RestatedMethod' | 'method: String' || ['RestatedMethodImpl', 'RestatedMethod.method', 'State the rules on the contract', 'take the differing one off the implementation']
        'a class rule that differs, beside a fluent accessor that states the contract again'| 'ModelRuleSpec.restatedFluent' | 'RestatedFluent' | 'prop: String' || ['RestatedFluentImpl', 'RestatedFluent.prop', 'State the rules on the contract', 'take the differing one off the implementation']
        'a class rule beside a rule on a setter, in Groovy'                   | 'ModelRuleSpec.groovySetter' | 'GroovySetter' | 'prop: String' || ['GroovySetterImpl', 'GroovySetter.prop']
        'a class rule beside a second getter of a boolean property, in Groovy'| 'ModelRuleSpec.groovyGetters' | 'GroovyGetters' | 'prop: Boolean' || ['GroovyGettersImpl', 'GroovyGetters.prop']
        'a rule on a getter that implements a method of the contract, in Groovy'| 'ModelRuleSpec.groovyPair' | 'GroovyPair' | 'prop: String' || ['GroovyPairImpl', 'GroovyPair.prop']
        'a rule of an implementation behind a resolver field'     | 'ModelRuleSpec.resolverDiffers'    | 'ResolverDiffers' | 'prop: String resolved: String' || ['ResolverDiffersImpl', 'ResolverDiffers.']
    }

    void "a rule of the implementation is found whatever shape its member has: #pair"() {
        when:
        String argument = pair == 'Arguments' ? '(key: String)' : ''
        start("ModelRulePairs.$pair", "type Query { model: Pair } type Pair { $field$argument: $type }")

        then:
        Exception failure = thrown()
        [pair + 'Impl', "Pair.$field", 'has a rule for the field'].every { failure.message.contains(it) }

        where:
        pair                          | field     | type
        'AccessorComponent'             | 'prop'      | 'String'
        'AccessorExplicit'              | 'prop'      | 'String'
        'AccessorMethod'                | 'prop'      | 'String'
        'AccessorFluentClass'           | 'prop'      | 'String'
        'AccessorNamedComponent'        | 'prop'      | 'String'
        'AccessorWeaker'                | 'prop'      | 'String'
        'AccessorGetterBeside'          | 'prop'      | 'String'
        'OwnNameGetter'                 | 'getProp'   | 'String'
        'OwnNameComponent'              | 'getProp'   | 'String'
        'RenamedAccessorComponent'      | 'renamed'   | 'String'
        'RenamedGetterClass'            | 'renamed'   | 'String'
        'RenamedGetterComponent'        | 'renamed'   | 'String'
        'RenamedGetterListed'           | 'renamed'   | 'String'
        'GetterClass'                   | 'prop'      | 'String'
        'GetterComponent'               | 'prop'      | 'String'
        'GetterListed'                  | 'prop'      | 'String'
        'GetterListedBesideComponent'   | 'prop'      | 'String'
        'GetterComponentBesideListed'   | 'prop'      | 'String'
        'BooleanClass'                  | 'prop'      | 'Boolean'
        'BooleanComponent'              | 'prop'      | 'Boolean'
        'BooleanListed'                 | 'prop'      | 'Boolean'
        'FluentComponent'               | 'prop'      | 'String'
        'FluentListed'                  | 'prop'      | 'String'
        'PrefixComponent'               | 'prop'      | 'String'
        'PrefixListed'                  | 'prop'      | 'String'
        'Arguments'                     | 'prop'      | 'String'
        'OwnAnnotation'                 | 'prop'      | 'String'
    }

    void "a class with a rule of its own starts below an unmapped annotation"() {
        when:
        ApplicationContext own = start('ModelRuleSpec.belowWithRule', 'type Query { model: BelowWithRule } type BelowWithRule { own: String }')

        then:
        outcome(run(own, '{ model { own } }', null)) == 'UNAUTHENTICATED'
        outcome(run(own, '{ model { own } }', 'MODEL')) == 'ok'

        cleanup:
        own?.close()
    }

    void "without the module nothing is checked"() {
        when:
        ApplicationContext open = start('ModelRuleSpec.classDiffers', 'type Query { model: ClassDiffers } type ClassDiffers { prop: String }',
                ['micronaut.graphql.tools.security.enabled': false])

        then:
        outcome(run(open, '{ model { prop } }', null)) == 'ok'

        cleanup:
        open?.close()
    }
}

@GraphQLType @Secured('MODEL')
class Bean {
    String prop = 'prop'
    @Secured('MEMBER') String getPropOwn() { 'own' }
    @GraphQLField String method() { 'method' }
    @GraphQLField @Secured('MEMBER') String methodOwn() { 'own' }
    @Secured([]) String getPropEmpty() { 'empty' }
    @GraphQLField @Secured([]) String methodEmpty() { 'empty' }
    @Secured(SecurityRule.IS_ANONYMOUS) String getPropAnon() { 'anon' }
    @GraphQLField @Secured(SecurityRule.IS_ANONYMOUS) String methodAnon() { 'anon' }
    @Secured(SecurityRule.DENY_ALL) String getPropDeny() { 'deny' }
}

@Singleton @GraphQLTypeResolver(Bean) @Requires(property = 'spec.name', value = 'ModelRuleSpec')
class BeanFields {
    String resolved(Bean source) { 'resolved' }
    @Secured('MEMBER') String resolvedOwn(Bean source) { 'own' }
    @Secured([]) String resolvedEmpty(Bean source) { 'empty' }
    @Secured(SecurityRule.IS_ANONYMOUS) String resolvedAnon(Bean source) { 'anon' }
}

@GraphQLType @Secured('MODEL')
class Classed {
    String prop = 'prop'
    @GraphQLField String method() { 'method' }
}

@Singleton @GraphQLTypeResolver(Classed) @Secured('RESOLVER') @Requires(property = 'spec.name', value = 'ModelRuleSpec')
class ClassedFields {
    String resolved(Classed source) { 'resolved' }
    @Secured('MEMBER') String resolvedOwn(Classed source) { 'own' }
    @Secured([]) String resolvedEmpty(Classed source) { 'empty' }
}

@GraphQLType @Secured('MODEL')
class Reopened {
    String prop = 'prop'
}

@Singleton @GraphQLTypeResolver(Reopened) @Secured(SecurityRule.IS_ANONYMOUS) @Requires(property = 'spec.name', value = 'ModelRuleSpec')
class ReopenedFields {
    String resolved(Reopened source) { 'resolved' }
}

@GraphQLType
class OpenModel {
    String prop = 'prop'
}

@Singleton @GraphQLTypeResolver(OpenModel) @Secured('RESOLVER') @Requires(property = 'spec.name', value = 'ModelRuleSpec')
class OpenModelFields {
    String resolved(OpenModel source) { 'resolved' }
}

@Secured('MODEL')
class RuledBase {
    String inherited = 'inherited'
}

@GraphQLType
class Sub extends RuledBase {
    String own = 'own'
}

@Secured('MODEL')
interface RuledContractless {
    String getDeclared()
}

@GraphQLType
class RuledImpl implements RuledContractless {
    String own = 'own'
    String declared = 'declared'
}

@Retention(RetentionPolicy.RUNTIME)
@Inherited
@Secured('MODEL')
@interface ModelOnly {
}

@GraphQLType @ModelOnly
class Stereo {
    String prop = 'prop'
}

@GraphQLType @Secured(SecurityRule.DENY_ALL)
class DeniedModel {
    String prop = 'prop'
}

@GraphQLType @Secured(SecurityRule.IS_ANONYMOUS)
class AnonModel {
    String prop = 'prop'
}

@Introspected
interface Named {
}

@GraphQLType(name = 'Labelled') @Secured('MODEL')
class Labelled implements Named {
    String prop = 'prop'
}

// the rule of the interface must not count for the fields that its resolver serves: the object type is Labelled
@Singleton @GraphQLTypeResolver(Named) @Requires(property = 'spec.name', value = 'ModelRuleSpec')
class NamedFields {
    String label(Named source) { 'label' }
    @Secured('MEMBER') String labelOwn(Named source) { 'own' }
}

@GraphQLType
class Free {
    String prop = 'prop'
    @GraphQLField String method() { 'method' }
}

@Singleton @GraphQLTypeResolver(Free) @Requires(property = 'spec.name', value = 'ModelRuleSpec')
class FreeFields {
    String resolved(Free source) { 'resolved' }
}

@GraphQLType @Secured('MODEL')
class Session {
    String token = 'token'
}

@GraphQLType @Secured('MODEL')
class StrictSession {
    String token = 'token'
}

// the same rules on both
@Introspected @Secured('MODEL')
interface SameContract {
    String getProp()
    @GraphQLField @Secured('MEMBER') String method()
}

@GraphQLType(SameContract) @Secured('MODEL')
class SameContractImpl implements SameContract {
    String prop = 'prop'
    @Override @GraphQLField @Secured('MEMBER') String method() { 'method' }
}

// no rule on the implementation
@Introspected @Secured('MODEL')
interface BareContract {
    String getProp()
}

@GraphQLType(BareContract)
class BareContractImpl implements BareContract {
    String prop = 'prop'
}

// the implementation declares nothing, and what it inherits from the contract is no rule of its own
@Introspected @Secured('MODEL')
interface InheritingContract {
    @Secured('MEMBER') String getProp()
    @GraphQLField @Secured('MEMBER') String method()
    String getOther()
}

@GraphQLType(InheritingContract)
class InheritingContractImpl implements InheritingContract {
    String prop = 'prop'
    String other = 'other'
    @Override String method() { 'method' }
}

// open on both sides
@Introspected
interface LenientContract {
    String getProp()
}

@GraphQLType(LenientContract) @Secured(SecurityRule.IS_ANONYMOUS)
class LenientContractImpl implements LenientContract {
    String prop = 'prop'
}

@Introspected
interface UnmarkedContract {
    @GraphQLField String method()
}

@GraphQLType(UnmarkedContract)
class UnmarkedContractImpl implements UnmarkedContract {
    @Override @Secured('MEMBER') String method() { 'method' }
}

@Secured('MODEL')
interface ModelRuled {
}

@Secured('MEMBER')
interface MemberRuled {
}

@GraphQLType
class ModelThenMember implements ModelRuled, MemberRuled {
    String prop = 'prop'
}

@GraphQLType
class MemberThenModel implements MemberRuled, ModelRuled {
    String prop = 'prop'
}

@Introspected @Secured('MODEL')
interface Repeated {
    @Secured('MEMBER') String getProp()
    @GraphQLField @Secured('MEMBER') String method()
    @Secured(SecurityRule.IS_ANONYMOUS) String getOpen()
}

@GraphQLType(Repeated) @Secured('MODEL')
class RepeatedImpl implements Repeated {
    String prop = 'prop'
    String open = 'open'
    @Override @GraphQLField String method() { 'method' }
}

@Introspected @Secured('MODEL')
interface StatedAgain {
    @GraphQLField @Secured('MEMBER') String method()
}

@GraphQLType(StatedAgain) @Secured('MODEL')
class StatedAgainImpl implements StatedAgain {
    @Override @GraphQLField @Secured('MODEL') String method() { 'method' }
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec.statedAgain')
class StatedAgainQueries {
    StatedAgain model() { new StatedAgainImpl() }
}

@Secured(SecurityRule.IS_ANONYMOUS)
interface OpenFace {
}

@GraphQLType
class OpenedLast implements ModelRuled, OpenFace {
    String prop = 'prop'
}

@GraphQLType @ModelOnly
class OwnBelowOpen implements OpenFace {
    String prop = 'prop'
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec')
class ModelRuleQueries {
    Bean bean() { new Bean() }
    Classed classed() { new Classed() }
    Reopened reopened() { new Reopened() }
    OpenModel open() { new OpenModel() }
    Sub sub() { new Sub() }
    RuledImpl ruled() { new RuledImpl() }
    Stereo stereo() { new Stereo() }
    DeniedModel denied() { new DeniedModel() }
    AnonModel anon() { new AnonModel() }
    Labelled labelled() { new Labelled() }
    Named named() { new Labelled() }
    Free free() { new Free() }
    SameContract same() { new SameContractImpl() }
    BareContract bare() { new BareContractImpl() }
    InheritingContract inherited() { new InheritingContractImpl() }
    LenientContract lenient() { new LenientContractImpl() }
    UnmarkedContract unmarked() { new UnmarkedContractImpl() }
    ModelThenMember modelThenMember() { new ModelThenMember() }
    MemberThenModel memberThenModel() { new MemberThenModel() }
    Repeated repeated() { new RepeatedImpl() }
    OpenedLast openedLast() { new OpenedLast() }
    OwnBelowOpen ownBelowOpen() { new OwnBelowOpen() }
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec')
class ModelRuleMutations {
    Session login() { new Session() }
    StrictSession strictLogin() { new StrictSession() }
}

@GraphQLType @Secured('#{1 == 1}')
class ExpressionModel {
    String prop = 'prop'
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec.expression')
class ExpressionQueries {
    ExpressionModel model() { new ExpressionModel() }
}

@Introspected
interface ClassDiffers {
    String getProp()
}

@GraphQLType(ClassDiffers) @Secured('MODEL')
class ClassDiffersImpl implements ClassDiffers {
    String prop = 'prop'
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec.classDiffers')
class ClassDiffersQueries {
    ClassDiffers model() { new ClassDiffersImpl() }
}

@Introspected
interface PropertyDiffers {
    String getProp()
}

@GraphQLType(PropertyDiffers)
class PropertyDiffersImpl implements PropertyDiffers {
    @Override @Secured('MEMBER') String getProp() { 'prop' }
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec.propertyDiffers')
class PropertyDiffersQueries {
    PropertyDiffers model() { new PropertyDiffersImpl() }
}

@Introspected
interface MethodDiffers {
    @GraphQLField String method()
}

@GraphQLType(MethodDiffers)
class MethodDiffersImpl implements MethodDiffers {
    @Override @GraphQLField @Secured('MEMBER') String method() { 'method' }
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec.methodDiffers')
class MethodDiffersQueries {
    MethodDiffers model() { new MethodDiffersImpl() }
}

@Introspected @Secured('MODEL')
interface OtherRule {
    String getProp()
}

@GraphQLType(OtherRule) @Secured('MEMBER')
class OtherRuleImpl implements OtherRule {
    String prop = 'prop'
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec.otherRule')
class OtherRuleQueries {
    OtherRule model() { new OtherRuleImpl() }
}

@Introspected
interface ResolverDiffers {
    String getProp()
}

@GraphQLType(ResolverDiffers) @Secured('MODEL')
class ResolverDiffersImpl implements ResolverDiffers {
    String prop = 'prop'
}

@Singleton @GraphQLTypeResolver(ResolverDiffers) @Requires(property = 'spec.name', value = 'ModelRuleSpec.resolverDiffers')
class ResolverDiffersFields {
    String resolved(ResolverDiffers source) { 'resolved' }
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec.resolverDiffers')
class ResolverDiffersQueries {
    ResolverDiffers model() { new ResolverDiffersImpl() }
}

@Introspected
interface GroovySetter {
    String getProp()
}

@GraphQLType(GroovySetter) @Secured('MEMBER')
class GroovySetterImpl implements GroovySetter {
    private String value = 'prop'
    @Override String getProp() { value }
    @Secured(SecurityRule.IS_ANONYMOUS) void setProp(String prop) { value = prop }
}

@Introspected
interface GroovyGetters {
    boolean isProp()
}

@GraphQLType(GroovyGetters) @Secured('MEMBER')
class GroovyGettersImpl implements GroovyGetters {
    @Override boolean isProp() { true }
    @Secured(SecurityRule.IS_ANONYMOUS) boolean getProp() { true }
}

@Introspected
interface GroovyPair {
    @GraphQLField('prop') String getProp()
}

@GraphQLType(GroovyPair)
class GroovyPairImpl implements GroovyPair {
    @Override @Secured('MEMBER') String getProp() { 'prop' }
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec.groovySetter')
class GroovySetterQueries {
    GroovySetter model() { new GroovySetterImpl() }
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec.groovyGetters')
class GroovyGettersQueries {
    GroovyGetters model() { new GroovyGettersImpl() }
}

@Singleton @GraphQLRootResolver @Requires(property = 'spec.name', value = 'ModelRuleSpec.groovyPair')
class GroovyPairQueries {
    GroovyPair model() { new GroovyPairImpl() }
}
