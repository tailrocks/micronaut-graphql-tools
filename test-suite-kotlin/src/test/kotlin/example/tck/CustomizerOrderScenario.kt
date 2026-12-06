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
package example.tck

import graphql.GraphQL
import graphql.GraphQLError
import graphql.GraphqlErrorBuilder
import graphql.schema.GraphQLSchema
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Order
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLBuilderCustomizer
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer
import io.micronaut.graphql.tools.customizer.GraphQLSchemaCustomizer
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer
import jakarta.inject.Singleton
import java.util.concurrent.CopyOnWriteArrayList

// The fixtures of the TCK scenario `customizer-order`: several customizer beans of each type, declared in a different order
// than their @Order, that each record their call. Every customizer runs, lowest order first.

@Singleton
@Requires(property = "tck.scenario", value = "customizer-order")
class OrderCalls {
    val names: MutableList<String> = CopyOnWriteArrayList()

    fun with(prefix: String): List<String> = names.filter { it.startsWith(prefix) }
}

private fun describe(calls: OrderCalls, schema: GraphQLSchema, name: String): GraphQLSchema {
    calls.names.add("schema-$name")
    return schema.transform { builder ->
        builder.description(if (schema.description == null) name else schema.description + "," + name)
    }
}

private fun trace(calls: OrderCalls, errors: List<GraphQLError>, name: String): List<GraphQLError> {
    calls.names.add("errors-$name")
    return errors.map { error ->
        val extensions: MutableMap<String, Any?> = LinkedHashMap(error.extensions ?: emptyMap())
        val previous = extensions["trace"]
        extensions["trace"] = if (previous == null) name else "$previous,$name"
        GraphqlErrorBuilder.newError()
            .message(error.message).path(error.path).locations(error.locations)
            .errorType(error.errorType).extensions(extensions).build()
    }
}

@Singleton
@Order(30)
@Requires(property = "tck.scenario", value = "customizer-order")
class HighOrderSchema(private val calls: OrderCalls) : GraphQLSchemaCustomizer {
    override fun customize(schema: GraphQLSchema): GraphQLSchema = describe(calls, schema, "high")
}

@Singleton
@Order(10)
@Requires(property = "tck.scenario", value = "customizer-order")
class LowOrderSchema(private val calls: OrderCalls) : GraphQLSchemaCustomizer {
    override fun customize(schema: GraphQLSchema): GraphQLSchema = describe(calls, schema, "low")
}

@Singleton
@Order(20)
@Requires(property = "tck.scenario", value = "customizer-order")
class MiddleOrderSchema(private val calls: OrderCalls) : GraphQLSchemaCustomizer {
    override fun customize(schema: GraphQLSchema): GraphQLSchema = describe(calls, schema, "middle")
}

@Singleton
@Order(3)
@Requires(property = "tck.scenario", value = "customizer-order")
class HighOrderErrors(private val calls: OrderCalls) : GraphQLErrorsCustomizer {
    override fun customize(errors: List<GraphQLError>): List<GraphQLError> = trace(calls, errors, "high")
}

@Singleton
@Order(1)
@Requires(property = "tck.scenario", value = "customizer-order")
class LowOrderErrors(private val calls: OrderCalls) : GraphQLErrorsCustomizer {
    override fun customize(errors: List<GraphQLError>): List<GraphQLError> = trace(calls, errors, "low")
}

@Singleton
@Order(2)
@Requires(property = "tck.scenario", value = "customizer-order")
class MiddleOrderErrors(private val calls: OrderCalls) : GraphQLErrorsCustomizer {
    override fun customize(errors: List<GraphQLError>): List<GraphQLError> = trace(calls, errors, "middle")
}

@Singleton
@Order(2)
@Requires(property = "tck.scenario", value = "customizer-order")
class SecondOrderRegistry(private val calls: OrderCalls) : GraphQLTypeDefinitionRegistryCustomizer {
    override fun customize(registry: TypeDefinitionRegistry) {
        calls.names.add("registry-second")
        val sawFirst = (registry.objectTypeExtensions()["Query"] ?: emptyList()).any { extension ->
            extension.fieldDefinitions.any { it.name == "orderFirst" }
        }
        if (sawFirst) {
            calls.names.add("registry-second-saw-first")
        }
        registry.merge(SchemaParser().parse("extend type Query { orderSecond: String }"))
    }
}

@Singleton
@Order(1)
@Requires(property = "tck.scenario", value = "customizer-order")
class FirstOrderRegistry(private val calls: OrderCalls) : GraphQLTypeDefinitionRegistryCustomizer {
    override fun customize(registry: TypeDefinitionRegistry) {
        calls.names.add("registry-first")
        registry.merge(SchemaParser().parse("extend type Query { orderFirst: String }"))
    }
}

@Singleton
@Order(2)
@Requires(property = "tck.scenario", value = "customizer-order")
class SecondOrderBuilder(private val calls: OrderCalls) : GraphQLBuilderCustomizer {
    override fun customize(builder: GraphQL.Builder) {
        calls.names.add("builder-second")
    }
}

@Singleton
@Order(1)
@Requires(property = "tck.scenario", value = "customizer-order")
class FirstOrderBuilder(private val calls: OrderCalls) : GraphQLBuilderCustomizer {
    override fun customize(builder: GraphQL.Builder) {
        calls.names.add("builder-first")
    }
}

@Singleton
@GraphQLRootResolver
@Requires(property = "tck.scenario", value = "customizer-order")
class CustomizerOrderQueries(private val calls: OrderCalls) {

    fun orderSchemaCalls(): List<String> = calls.with("schema-")

    fun orderRegistryCalls(): List<String> = calls.with("registry-")

    fun orderBuilderCalls(): List<String> = calls.with("builder-")

    fun orderBoom(): String = throw IllegalStateException("boom")

    fun orderFirst(): String = "first"

    fun orderSecond(): String = "second"
}
