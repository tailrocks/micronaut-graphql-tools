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
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledIfSystemProperty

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
