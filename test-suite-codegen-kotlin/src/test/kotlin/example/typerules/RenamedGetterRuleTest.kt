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
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.security.GraphQLSecurity
import io.micronaut.security.annotation.Secured
import io.micronaut.security.authentication.Authentication
import jakarta.inject.Singleton
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// A field that is bound on the property, because the property names it on its getter, keeps the rule that stands on the getter.
class RenamedGetterRuleTest {

    @Test
    fun theRuleOfARenamedGetterGuardsTheField() {
        ApplicationContext.run(mapOf(
            "spec.name" to "renamed-getter-rules",
            "micronaut.graphql.tools.schema.locations" to "classpath:graphql/schema.graphqls,classpath:generator/types.graphqls,classpath:renamed-getter-rules/query.graphqls",
            "micronaut.graphql.tools.strict" to "false",
            "micronaut.graphql.tools.manifest.enabled" to "false",
        )).use { context ->
            val graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
            val fields = listOf("ios", "ab", "upper", "present", "ignored", "index")
            val allowed = fields.associateWith { field ->
                listOf("MEMBER", "OTHER").filter { role ->
                    graphQL.execute(ExecutionInput.newExecutionInput().query("{ guardedDevice { $field } }")
                        .graphQLContext(mapOf(GraphQLSecurity.AUTHENTICATION_KEY to Authentication.build("caller", listOf(role))))
                        .build()).errors.isEmpty()
                }
            }
            assertEquals(fields.associateWith { listOf("MEMBER") }, allowed)
        }
    }

    @Introspected
    class GuardedDevice(
        @get:Secured("MEMBER") @get:GraphQLField("ios") val iOSVersion: String,
        @get:Secured("MEMBER") @get:GraphQLField("ab") var aB: String,
        @get:Secured("MEMBER") @get:GraphQLField("upper") val Upper: String,
        @get:Secured("MEMBER") @get:GraphQLField("present") val isGift: Boolean,
        @get:Secured("MEMBER") @get:GraphQLField("ignored") @set:GraphQLIgnore var iPad: String,
        @get:Secured("MEMBER") @get:GraphQLField("index") @set:GraphQLField("index") var xIndex: String)

    @Singleton
    @Requires(property = "spec.name", value = "renamed-getter-rules")
    @GraphQLRootResolver
    class GuardedDeviceQueries {
        fun guardedDevice() = GuardedDevice("ios", "ab", "upper", true, "ignored", "index")
    }
}
