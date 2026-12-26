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
package example.typerules

import graphql.ExecutionInput
import graphql.ExecutionResult
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import graphql.Scalars
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Bean as BeanMethod
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping
import io.micronaut.graphql.tools.security.GraphQLSecurity
import io.micronaut.security.annotation.Secured
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.rules.SecurityRule
import jakarta.inject.Singleton
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

// A rule on the class bound to an object type guards every field of the type, over hand-written Kotlin models under the selected processor.
// The nearest rule decides alone: the one of the member, then that of the resolver class, then that of the bound class.
class TypeRuleTest {

    @Test
    fun theNearestRuleDecidesAlone() {
        val everybody = listOf(null, "MODEL", "RESOLVER", "MEMBER")
        val model = listOf("MODEL")
        val member = listOf("MEMBER")
        val expected = mapOf(
            "bean.prop" to model, "bean.propOwn" to member, "bean.propEmpty" to emptyList(), "bean.propAnon" to everybody,
            "bean.method" to model, "bean.methodOwn" to member, "bean.methodEmpty" to emptyList(), "bean.methodAnon" to everybody,
            "bean.resolved" to model, "bean.resolvedOwn" to member,
            "classed.prop" to model, "classed.method" to model, "classed.resolved" to listOf("RESOLVER"), "classed.resolvedOwn" to member,
            "dataModel.id" to model, "dataModel.own" to member,
            "tagged.label" to model,
            // two interfaces that each have a rule: the class metadata holds the one of the interface written last
            "modelThenMember.prop" to member, "memberThenModel.prop" to model,
            "free.prop" to everybody, "free.method" to everybody,
            "same.prop" to model, "same.method" to member,
            "inherited.prop" to member, "inherited.method" to member, "inherited.other" to model)

        start("schema", "type-rules").use { context ->
            val actual = expected.keys.associateWith { coordinate ->
                val (type, field) = coordinate.split('.')
                everybody.filter { run(context, "{ $type { $field } }", it).errors.isEmpty() }
            }
            assertEquals(expected, actual)
        }
    }

    @Test
    fun aRuleOfAnImplementationThatTheContractDoesNotHaveFailsTheStart() {
        val cases = mapOf("class" to "ClassDiffers", "property" to "PropertyDiffers", "method" to "MethodDiffers",
            // the rule of a setter, a second getter of a boolean property, and a getter that implements a method of the contract
            "setter" to "SetterDiffers", "flag" to "FlagDiffers", "pair" to "PairDiffers",
            // a primitive parameter where the contract has a type variable
            "argument" to "ArgumentDiffers")
        assertAll(cases.map { (spec, contract) -> Executable {
            val schema = if (spec == "flag" || spec == "argument") spec else "differs"
            val failure = assertThrows(Exception::class.java, { start(schema, "type-rules.$spec").close() }, spec)
            val messages = generateSequence<Throwable>(failure) { it.cause }.joinToString("\n") { it.message.orEmpty() }
            assertTrue(messages.contains("${contract}Impl") && messages.contains("differs from the rule of the contract"), "$spec: $messages")
        } })
    }

    private fun start(schema: String, spec: String): ApplicationContext = ApplicationContext.run(mapOf(
        "spec.name" to spec,
        // the library schema of the suite, which its own resolvers need, and its guard directive, with the types of this test added
        "micronaut.graphql.tools.schema.locations" to "classpath:graphql/schema.graphqls,classpath:generator/types.graphqls,classpath:type-rules/$schema.graphqls",
        "micronaut.graphql.tools.strict" to "false",
        "micronaut.graphql.tools.manifest.enabled" to "false"))

    private fun run(context: ApplicationContext, query: String, role: String?): ExecutionResult {
        val input = ExecutionInput.newExecutionInput().query(query)
        if (role != null) {
            input.graphQLContext(mapOf(GraphQLSecurity.AUTHENTICATION_KEY to Authentication.build("caller", listOf(role))))
        }
        return GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build().execute(input.build())
    }
}

@GraphQLType
@Secured("MODEL")
class Bean {
    val prop = "prop"

    @get:Secured("MEMBER")
    val propOwn = "own"

    @get:Secured(value = [])
    val propEmpty = "empty"

    @get:Secured(SecurityRule.IS_ANONYMOUS)
    val propAnon = "anon"

    @GraphQLField
    fun method() = "method"

    @GraphQLField
    @Secured("MEMBER")
    fun methodOwn() = "own"

    @GraphQLField
    @Secured(value = [])
    fun methodEmpty() = "empty"

    @GraphQLField
    @Secured(SecurityRule.IS_ANONYMOUS)
    fun methodAnon() = "anon"
}

@Singleton
@GraphQLTypeResolver(Bean::class)
@Requires(property = "spec.name", value = "type-rules")
class BeanFields {
    fun resolved(source: Bean) = "resolved"

    @Secured("MEMBER")
    fun resolvedOwn(source: Bean) = "own"
}

@GraphQLType
@Secured("MODEL")
class Classed {
    val prop = "prop"

    @GraphQLField
    fun method() = "method"
}

@Singleton
@GraphQLTypeResolver(Classed::class)
@Secured("RESOLVER")
@Requires(property = "spec.name", value = "type-rules")
class ClassedFields {
    fun resolved(source: Classed) = "resolved"

    @Secured("MEMBER")
    fun resolvedOwn(source: Classed) = "own"
}

@GraphQLType
@Secured("MODEL")
data class DataModel(val id: String = "1", @get:Secured("MEMBER") val own: String = "own")

@Introspected
interface Named

@GraphQLType(name = "TypeRuleTagged")
@Secured("MODEL")
class TypeRuleTagged : Named

@Singleton
@GraphQLTypeResolver(Named::class)
@Requires(property = "spec.name", value = "type-rules")
class NamedFields {
    fun label(source: Named) = "label"
}

@Secured("MODEL")
interface ModelRuled

@Secured("MEMBER")
interface MemberRuled

@GraphQLType
class ModelThenMember : ModelRuled, MemberRuled {
    val prop = "prop"
}

@GraphQLType
class MemberThenModel : MemberRuled, ModelRuled {
    val prop = "prop"
}

@GraphQLType
class Free {
    val prop = "prop"

    @GraphQLField
    fun method() = "method"
}

@Introspected
@Secured("MODEL")
interface SameContract {
    val prop: String

    @GraphQLField
    @Secured("MEMBER")
    fun method(): String
}

@GraphQLType(SameContract::class)
@Secured("MODEL")
class SameContractImpl : SameContract {
    override val prop = "prop"

    @GraphQLField
    @Secured("MEMBER")
    override fun method() = "method"
}

@Introspected
@Secured("MODEL")
interface InheritingContract {
    @get:Secured("MEMBER")
    val prop: String

    @GraphQLField
    @Secured("MEMBER")
    fun method(): String

    val other: String
}

@GraphQLType(InheritingContract::class)
class InheritingContractImpl : InheritingContract {
    override val prop = "prop"
    override val other = "other"

    override fun method() = "method"
}

@Singleton
@GraphQLRootResolver
@Requires(property = "spec.name", value = "type-rules")
class TypeRuleQueries {
    fun bean() = Bean()
    fun classed() = Classed()
    fun dataModel() = DataModel()
    fun tagged() = TypeRuleTagged()
    fun named(): Named = TypeRuleTagged()
    fun modelThenMember() = ModelThenMember()
    fun memberThenModel() = MemberThenModel()
    fun free() = Free()
    fun same(): SameContract = SameContractImpl()
    fun inherited(): InheritingContract = InheritingContractImpl()
}

@Introspected
interface ClassDiffers {
    val prop: String

    @GraphQLField
    fun method(): String
}

@GraphQLType(ClassDiffers::class)
@Secured("MODEL")
class ClassDiffersImpl : ClassDiffers {
    override val prop = "prop"

    override fun method() = "method"
}

@Singleton
@GraphQLRootResolver
@Requires(property = "spec.name", value = "type-rules.class")
class ClassDiffersQueries {
    fun model(): ClassDiffers = ClassDiffersImpl()
}

@Introspected
interface PropertyDiffers {
    val prop: String

    @GraphQLField
    fun method(): String
}

@GraphQLType(PropertyDiffers::class)
class PropertyDiffersImpl : PropertyDiffers {
    @get:Secured("MEMBER")
    override val prop = "prop"

    override fun method() = "method"
}

@Singleton
@GraphQLRootResolver
@Requires(property = "spec.name", value = "type-rules.property")
class PropertyDiffersQueries {
    fun model(): PropertyDiffers = PropertyDiffersImpl()
}

@Introspected
interface MethodDiffers {
    val prop: String

    @GraphQLField
    fun method(): String
}

@GraphQLType(MethodDiffers::class)
class MethodDiffersImpl : MethodDiffers {
    override val prop = "prop"

    @GraphQLField
    @Secured("MEMBER")
    override fun method() = "method"
}

@Singleton
@GraphQLRootResolver
@Requires(property = "spec.name", value = "type-rules.method")
class MethodDiffersQueries {
    fun model(): MethodDiffers = MethodDiffersImpl()
}

@Introspected
interface SetterDiffers {
    val prop: String

    @GraphQLField
    fun method(): String
}

@GraphQLType(SetterDiffers::class)
@Secured("MEMBER")
class SetterDiffersImpl : SetterDiffers {
    @set:Secured(SecurityRule.IS_ANONYMOUS)
    override var prop = "prop"

    override fun method() = "method"
}

@Singleton
@GraphQLRootResolver
@Requires(property = "spec.name", value = "type-rules.setter")
class SetterDiffersQueries {
    fun model(): SetterDiffers = SetterDiffersImpl()
}

@Introspected
interface FlagDiffers {
    val isProp: Boolean
}

@GraphQLType(FlagDiffers::class)
@Secured("MEMBER")
class FlagDiffersImpl : FlagDiffers {
    override val isProp = true

    @Secured(SecurityRule.IS_ANONYMOUS)
    fun getProp() = true
}

@Singleton
@GraphQLRootResolver
@Requires(property = "spec.name", value = "type-rules.flag")
class FlagDiffersQueries {
    fun model(): FlagDiffers = FlagDiffersImpl()
}

@Introspected
interface PairDiffers {
    @GraphQLField("prop")
    fun getProp(): String

    @GraphQLField
    fun method(): String
}

@GraphQLType(PairDiffers::class)
class PairDiffersImpl : PairDiffers {
    @Secured("MEMBER")
    override fun getProp() = "prop"

    override fun method() = "method"
}

@Singleton
@GraphQLRootResolver
@Requires(property = "spec.name", value = "type-rules.pair")
class PairDiffersQueries {
    fun model(): PairDiffers = PairDiffersImpl()
}

@Introspected
interface ArgumentDiffers<T> {
    @GraphQLField
    fun method(arg: T): String
}

@GraphQLType(ArgumentDiffers::class)
class ArgumentDiffersImpl : ArgumentDiffers<Int> {
    @GraphQLField
    @Secured("MEMBER")
    override fun method(arg: Int) = "method $arg"
}

@Singleton
@GraphQLRootResolver
@Requires(property = "spec.name", value = "type-rules.argument")
class ArgumentDiffersQueries {
    fun model(): ArgumentDiffers<Int> = ArgumentDiffersImpl()
}

// a scalar that takes any value: the parameter of the contract is a type variable
@Factory
@Requires(property = "spec.name", value = "type-rules.argument")
class AnyArgumentScalar {
    @BeanMethod
    @Singleton
    fun any(): GraphQLScalarMapping = GraphQLScalarMapping.builder(Scalars.GraphQLInt.transform { it.name("Any") })
        .inputClasses(Any::class.java, Int::class.javaObjectType)
        .outputClasses(Any::class.java)
        .build()
}
