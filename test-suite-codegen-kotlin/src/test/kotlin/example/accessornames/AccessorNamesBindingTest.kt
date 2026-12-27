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
package example.accessornames

import example.accessornames.model.AccessorDevice
import example.accessornames.model.AccessorEntry
import example.accessornames.model.AccessorKeyword
import example.accessornames.model.AccessorPhone
import example.accessornames.model.AccessorTagged
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledIfSystemProperty
import org.junit.jupiter.api.condition.EnabledIfSystemProperty

// The names that Micronaut's introspection derives from an accessor differ from the schema names for some fields (getIOSVersion is the property
// IOSVersion, getUpper is upper). An application with generated open interfaces and models starts and answers them all, whoever implements the
// interface. iPadVersion is mapped with identifierMappings, which keeps working.
class AccessorNamesBindingTest {

    @Test
    @DisabledIfSystemProperty(named = "codegen.kotlin.processor", matches = "kapt",
        disabledReason = "kapt names a Kotlin property after its getter (getIOSVersion is IOSVersion), so the generated types are not bound; KSP keeps the name")
    fun anApplicationBindsFieldsWhoseAccessorNamesAnotherProperty() {
        ApplicationContext.run(mapOf(
            "accessor-names.probe" to "true",
            "micronaut.graphql.tools.schema.locations" to "classpath:graphql/schema.graphqls," +
                "classpath:accessor-names-types/types.graphqls,classpath:accessor-names-query/query.graphqls",
            "micronaut.graphql.tools.strict" to "false",
            "micronaut.graphql.tools.manifest.enabled" to "false",
            "micronaut.graphql.tools.allow.inert-directives" to "asInterface,open",
        )).use { context ->
            val result = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build().execute(
                "{ accessorDevice { iOSVersion aB Upper X Uri URL xIndex iPad" +
                    "Version } accessorPhone { iOSVersion aB Upper } accessorTagged { __typename iOSVersion aB Upper } accessorKeyword { case title default new { name } } }")

            assertTrue(result.errors.isEmpty(), result.errors.toString())
            val data = checkNotNull(result.getData<Map<String, Any?>>())
            val tagged = mapOf("iOSVersion" to "iOSVersion", "aB" to "aB", "Upper" to "Upper")
            assertEquals(
                mapOf(
                    "iOSVersion" to "iOSVersion",
                    "aB" to "aB",
                    "Upper" to "Upper",
                    "X" to "X",
                    "Uri" to "Uri",
                    "URL" to "URL",
                    "xIndex" to "xIndex",
                    "iPadVersion" to "iPadVersion"),
                data["accessorDevice"])
            assertEquals(tagged, data["accessorPhone"])
            assertEquals(mapOf("case" to "case", "title" to "title", "default" to listOf("default"),
                "new" to listOf(mapOf("name" to "new"))), data["accessorKeyword"])
            assertEquals(mapOf("__typename" to "AccessorPhone") + tagged, data["accessorTagged"])
        }
    }

    // A property that names its own field on the getter: kapt calls the property after the getter and KSP keeps its name, and both bind it
    @Test
    fun aPropertyThatNamesItsOwnFieldOnTheGetterBindsIt() {
        ApplicationContext.run(mapOf(
            "accessor-names.probe" to "annotated",
            "micronaut.graphql.tools.schema.locations" to "classpath:graphql/schema.graphqls,classpath:accessor-names-annotated/query.graphqls",
            "micronaut.graphql.tools.strict" to "false",
            "micronaut.graphql.tools.manifest.enabled" to "false",
            "micronaut.graphql.tools.allow.inert-directives" to emptyList<String>(),
        )).use { context ->
            val result = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
                .execute("{ annotatedDevice { iOSVersion aB Upper X isGift xIndex } }")

            assertTrue(result.errors.isEmpty(), result.errors.toString())
            val data = checkNotNull(result.getData<Map<String, Any>>())
            assertEquals(
                mapOf("iOSVersion" to "iOSVersion", "aB" to "aB", "Upper" to "Upper", "X" to "X", "isGift" to true, "xIndex" to "xIndex"),
                data["annotatedDevice"])
        }
    }

    // An abstract class and an interface as model types: the guard rule does not apply to them, and they are Kotlin all the same
    @Test
    fun anAbstractClassAndAnInterfaceBindAPropertyThatNamesItsOwnFieldOnTheGetter() {
        ApplicationContext.run(mapOf(
            "accessor-names.probe" to "abstract",
            "micronaut.graphql.tools.schema.locations" to "classpath:graphql/schema.graphqls,classpath:accessor-names-abstract/query.graphqls",
            "micronaut.graphql.tools.strict" to "false",
            "micronaut.graphql.tools.manifest.enabled" to "false",
            "micronaut.graphql.tools.allow.inert-directives" to emptyList<String>(),
        )).use { context ->
            val result = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
                .execute("{ abstractSensor { iOSVersion aB } namedSensor { iOSVersion aB } }")

            assertTrue(result.errors.isEmpty(), result.errors.toString())
            val data = checkNotNull(result.getData<Map<String, Any>>())
            val fields = mapOf("iOSVersion" to "iOSVersion", "aB" to "aB")
            assertEquals(mapOf("abstractSensor" to fields, "namedSensor" to fields), data)
        }
    }

    // the getters have bodies: an abstract getter is no introspected method, so the rule would not be asked about it
    @Introspected
    abstract class AbstractSensor {
        @get:GraphQLField("iOSVersion") val iOSVersion: String? = "iOSVersion"
        @get:GraphQLField("aB") val aB: String? = "aB"
    }

    @Introspected
    interface NamedSensor {
        @get:GraphQLField("iOSVersion") val iOSVersion: String? get() = "iOSVersion"
        @get:GraphQLField("aB") val aB: String? get() = "aB"
    }

    @Singleton
    @Requires(property = "accessor-names.probe", value = "abstract")
    @GraphQLRootResolver
    class AbstractQueries {
        fun abstractSensor(): AbstractSensor = object : AbstractSensor() {}

        fun namedSensor(): NamedSensor = object : NamedSensor {}
    }

    // A property that names another field on its getter: the getter renames the property, it is no second member of the field. The
    // properties have names that Micronaut derives differently from the getter (getIOSVersion is IOSVersion), with KSP and with kapt
    @Test
    fun aPropertyThatNamesAnotherFieldOnTheGetterBindsIt() {
        ApplicationContext.run(mapOf(
            "accessor-names.probe" to "renamed",
            "micronaut.graphql.tools.schema.locations" to "classpath:graphql/schema.graphqls,classpath:accessor-names-renamed/query.graphqls",
            "micronaut.graphql.tools.strict" to "false",
            "micronaut.graphql.tools.manifest.enabled" to "false",
            "micronaut.graphql.tools.allow.inert-directives" to emptyList<String>(),
        )).use { context ->
            val result = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
                .execute("{ renamedDevice { ios ab upper present index } }")

            assertTrue(result.errors.isEmpty(), result.errors.toString())
            val data = checkNotNull(result.getData<Map<String, Any>>())
            assertEquals(
                mapOf("ios" to "iOSVersion", "ab" to "aB", "upper" to "Upper", "present" to true, "index" to "xIndex"),
                data["renamedDevice"])
        }
    }

    // An ignored setter ignores the property, and the getter that names the field stays the member of the field
    @Test
    @DisabledIfSystemProperty(named = "codegen.kotlin.processor", matches = "kapt",
        disabledReason = "kapt calls the property IOSVersion and reads the getter as that ignored property, so nothing binds the field")
    fun aGetterBesideAnIgnoredSetterBindsItsField() {
        assertEquals(
            mapOf("ignoredOwnName" to mapOf("iOSVersion" to "own"), "ignoredOtherName" to mapOf("ios" to "other")),
            answer("ignored", "{ ignoredOwnName { iOSVersion } ignoredOtherName { ios } }"))
    }

    // A getter that Kotlin names differently leaves the name getIOSVersion to a method of the class, which is not dropped for the
    // property: KSP reads it as a second property, so the field stays ambiguous
    @Test
    @DisabledIfSystemProperty(named = "codegen.kotlin.processor", matches = "kapt", disabledReason = "see the test for kapt")
    fun aMethodBesideAGetterWithAnotherNameStaysAMember() {
        assertAmbiguous("own-method", "{ ownMethod { ios } }")
    }

    @Test
    @EnabledIfSystemProperty(named = "codegen.kotlin.processor", matches = "kapt",
        disabledReason = "only kapt reads the property through the method")
    fun aMethodBesideAGetterWithAnotherNameAnswersTheProperty() {
        assertEquals(mapOf("ownMethod" to mapOf("ios" to "method")), answer("own-method", "{ ownMethod { ios } }"))
    }

    // The setter of another property names the field too, and that property binds the name on its getter: a second source
    @Test
    @DisabledIfSystemProperty(named = "codegen.kotlin.processor", matches = "kapt",
        disabledReason = "kapt reads the getter of iOSVersion as its property's own, so the field has one member and starts, as before")
    fun aFieldThatTheGetterOfAnotherPropertyNamesStaysAmbiguous() {
        assertAmbiguous("second-source", "{ secondSource { ios } }")
    }

    private fun answer(probe: String, query: String): Any? =
        ApplicationContext.run(mapOf(
            "accessor-names.probe" to probe,
            "micronaut.graphql.tools.schema.locations" to "classpath:graphql/schema.graphqls,classpath:accessor-names-$probe/query.graphqls",
            "micronaut.graphql.tools.strict" to "false",
            "micronaut.graphql.tools.manifest.enabled" to "false",
            "micronaut.graphql.tools.allow.inert-directives" to emptyList<String>(),
        )).use { context ->
            val result = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build().execute(query)
            assertTrue(result.errors.isEmpty(), result.errors.toString())
            result.getData<Any>()
        }

    private fun assertAmbiguous(probe: String, query: String) {
        val failure = assertThrows(Exception::class.java) { answer(probe, query) }
        assertTrue(failure.message.orEmpty().contains("[multiple-methods-found]"), failure.message)
    }

    @Introspected
    class IgnoredOwnName(@get:GraphQLField("iOSVersion") @set:GraphQLIgnore var iOSVersion: String)

    @Introspected
    class IgnoredOtherName(@get:GraphQLField("ios") @set:GraphQLIgnore var iOSVersion: String)

    @Singleton
    @Requires(property = "accessor-names.probe", value = "ignored")
    @GraphQLRootResolver
    class IgnoredQueries {
        fun ignoredOwnName() = IgnoredOwnName("own")

        fun ignoredOtherName() = IgnoredOtherName("other")
    }

    @Introspected
    class OwnMethod(@set:GraphQLField("ios") @get:JvmName("readVersion") var iOSVersion: String) {
        @GraphQLField("ios")
        fun getIOSVersion(): String = "method"
    }

    @Singleton
    @Requires(property = "accessor-names.probe", value = "own-method")
    @GraphQLRootResolver
    class OwnMethodQueries {
        fun ownMethod() = OwnMethod("property")
    }

    @Introspected
    class SecondSource(
        @get:GraphQLField("other") @set:GraphQLField("ios") var title: String,
        @get:GraphQLField("ios") val iOSVersion: String)

    @Singleton
    @Requires(property = "accessor-names.probe", value = "second-source")
    @GraphQLRootResolver
    class SecondSourceQueries {
        fun secondSource() = SecondSource("title", "version")
    }

    @Introspected
    data class RenamedDevice(
        @get:GraphQLField("ios") val iOSVersion: String?,
        @get:GraphQLField("ab") var aB: String?,
        @get:GraphQLField("upper") val Upper: String?,
        @get:GraphQLField("present") val isGift: Boolean,
        @get:GraphQLField("index") @set:GraphQLField("index") var xIndex: String?)

    @Singleton
    @Requires(property = "accessor-names.probe", value = "renamed")
    @GraphQLRootResolver
    class RenamedQueries {
        fun renamedDevice() = RenamedDevice("iOSVersion", "aB", "Upper", true, "xIndex")
    }

    @Introspected
    data class AnnotatedDevice(
        @get:GraphQLField("iOSVersion") val iOSVersion: String?,
        @get:GraphQLField("aB") val aB: String?,
        @get:GraphQLField("Upper") val Upper: String?,
        @get:GraphQLField("X") var X: String?,
        @get:GraphQLField("isGift") val isGift: Boolean,
        @get:GraphQLField("xIndex") @set:GraphQLField("xIndex") var xIndex: String?)

    @Singleton
    @Requires(property = "accessor-names.probe", value = "annotated")
    @GraphQLRootResolver
    class AnnotatedQueries {
        fun annotatedDevice() = AnnotatedDevice("iOSVersion", "aB", "Upper", "X", true, "xIndex")
    }

    class HandWrittenDevice : AccessorDevice {
        override val iOSVersion: String? = "iOSVersion"
        override val aB: String? = "aB"
        override val Upper: String? = "Upper"
        override val X: String? = "X"
        override val Uri: String? = "Uri"
        override val URL: String? = "URL"
        override val xIndex: String? = "xIndex"
        override val ipadVersion: String? = "iPadVersion"
    }

    @Singleton
    @Requires(property = "accessor-names.probe", value = "true")
    @GraphQLRootResolver
    class Queries {
        fun accessorDevice(): AccessorDevice = HandWrittenDevice()

        fun accessorPhone(): AccessorPhone = AccessorPhone(iOSVersion = "iOSVersion", aB = "aB", Upper = "Upper")

        fun accessorTagged(): AccessorTagged = accessorPhone()

        fun accessorKeyword(): AccessorKeyword = AccessorKeyword(caseValue = "case", title = "title",
            defaultValues = listOf("default"), newEntries = listOf(AccessorEntry("new")))
    }
}
