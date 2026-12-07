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
import groovy.transform.CompileStatic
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

@CompileStatic
@Singleton
@Requires(property = 'tck.scenario', value = 'customizer-order')
class OrderCalls {
    final List<String> names = new CopyOnWriteArrayList<String>()

    List<String> with(String prefix) {
        return names.findAll { it.startsWith(prefix) }
    }
}

@CompileStatic
class OrderSupport {

    static GraphQLSchema describe(OrderCalls calls, GraphQLSchema schema, String name) {
        calls.names.add('schema-' + name)
        String description = schema.description == null ? name : schema.description + ',' + name
        return schema.transform { GraphQLSchema.Builder builder -> builder.description(description) }
    }

    static List<GraphQLError> trace(OrderCalls calls, List<GraphQLError> errors, String name) {
        calls.names.add('errors-' + name)
        return errors.collect { GraphQLError error ->
            Map<String, Object> extensions = new LinkedHashMap<String, Object>(error.extensions == null ? [:] : error.extensions)
            Object previous = extensions.get('trace')
            extensions.put('trace', previous == null ? name : String.valueOf(previous) + ',' + name)
            (GraphQLError) GraphqlErrorBuilder.newError()
                    .message(error.message).path(error.path).locations(error.locations)
                    .errorType(error.errorType).extensions(extensions).build()
        }
    }
}

@CompileStatic
@Singleton
@Order(30)
@Requires(property = 'tck.scenario', value = 'customizer-order')
class HighOrderSchema implements GraphQLSchemaCustomizer {
    private final OrderCalls calls

    HighOrderSchema(OrderCalls calls) { this.calls = calls }

    @Override
    GraphQLSchema customize(GraphQLSchema schema) { OrderSupport.describe(calls, schema, 'high') }
}

@CompileStatic
@Singleton
@Order(10)
@Requires(property = 'tck.scenario', value = 'customizer-order')
class LowOrderSchema implements GraphQLSchemaCustomizer {
    private final OrderCalls calls

    LowOrderSchema(OrderCalls calls) { this.calls = calls }

    @Override
    GraphQLSchema customize(GraphQLSchema schema) { OrderSupport.describe(calls, schema, 'low') }
}

@CompileStatic
@Singleton
@Order(20)
@Requires(property = 'tck.scenario', value = 'customizer-order')
class MiddleOrderSchema implements GraphQLSchemaCustomizer {
    private final OrderCalls calls

    MiddleOrderSchema(OrderCalls calls) { this.calls = calls }

    @Override
    GraphQLSchema customize(GraphQLSchema schema) { OrderSupport.describe(calls, schema, 'middle') }
}

@CompileStatic
@Singleton
@Order(3)
@Requires(property = 'tck.scenario', value = 'customizer-order')
class HighOrderErrors implements GraphQLErrorsCustomizer {
    private final OrderCalls calls

    HighOrderErrors(OrderCalls calls) { this.calls = calls }

    @Override
    List<GraphQLError> customize(List<GraphQLError> errors) { OrderSupport.trace(calls, errors, 'high') }
}

@CompileStatic
@Singleton
@Order(1)
@Requires(property = 'tck.scenario', value = 'customizer-order')
class LowOrderErrors implements GraphQLErrorsCustomizer {
    private final OrderCalls calls

    LowOrderErrors(OrderCalls calls) { this.calls = calls }

    @Override
    List<GraphQLError> customize(List<GraphQLError> errors) { OrderSupport.trace(calls, errors, 'low') }
}

@CompileStatic
@Singleton
@Order(2)
@Requires(property = 'tck.scenario', value = 'customizer-order')
class MiddleOrderErrors implements GraphQLErrorsCustomizer {
    private final OrderCalls calls

    MiddleOrderErrors(OrderCalls calls) { this.calls = calls }

    @Override
    List<GraphQLError> customize(List<GraphQLError> errors) { OrderSupport.trace(calls, errors, 'middle') }
}

@CompileStatic
@Singleton
@Order(2)
@Requires(property = 'tck.scenario', value = 'customizer-order')
class SecondOrderRegistry implements GraphQLTypeDefinitionRegistryCustomizer {
    private final OrderCalls calls

    SecondOrderRegistry(OrderCalls calls) { this.calls = calls }

    @Override
    void customize(TypeDefinitionRegistry registry) {
        calls.names.add('registry-second')
        boolean sawFirst = (registry.objectTypeExtensions().get('Query') ?: []).any { extension ->
            extension.fieldDefinitions.any { it.name == 'orderFirst' }
        }
        if (sawFirst) {
            calls.names.add('registry-second-saw-first')
        }
        registry.merge(new SchemaParser().parse('extend type Query { orderSecond: String }'))
    }
}

@CompileStatic
@Singleton
@Order(1)
@Requires(property = 'tck.scenario', value = 'customizer-order')
class FirstOrderRegistry implements GraphQLTypeDefinitionRegistryCustomizer {
    private final OrderCalls calls

    FirstOrderRegistry(OrderCalls calls) { this.calls = calls }

    @Override
    void customize(TypeDefinitionRegistry registry) {
        calls.names.add('registry-first')
        registry.merge(new SchemaParser().parse('extend type Query { orderFirst: String }'))
    }
}

@CompileStatic
@Singleton
@Order(2)
@Requires(property = 'tck.scenario', value = 'customizer-order')
class SecondOrderBuilder implements GraphQLBuilderCustomizer {
    private final OrderCalls calls

    SecondOrderBuilder(OrderCalls calls) { this.calls = calls }

    @Override
    void customize(GraphQL.Builder builder) { calls.names.add('builder-second') }
}

@CompileStatic
@Singleton
@Order(1)
@Requires(property = 'tck.scenario', value = 'customizer-order')
class FirstOrderBuilder implements GraphQLBuilderCustomizer {
    private final OrderCalls calls

    FirstOrderBuilder(OrderCalls calls) { this.calls = calls }

    @Override
    void customize(GraphQL.Builder builder) { calls.names.add('builder-first') }
}

@CompileStatic
@Singleton
@GraphQLRootResolver
@Requires(property = 'tck.scenario', value = 'customizer-order')
class CustomizerOrderQueries {
    private final OrderCalls calls

    CustomizerOrderQueries(OrderCalls calls) { this.calls = calls }

    List<String> orderSchemaCalls() { calls.with('schema-') }

    List<String> orderRegistryCalls() { calls.with('registry-') }

    List<String> orderBuilderCalls() { calls.with('builder-') }

    String orderBoom() { throw new IllegalStateException('boom') }

    String orderFirst() { 'first' }

    String orderSecond() { 'second' }
}
