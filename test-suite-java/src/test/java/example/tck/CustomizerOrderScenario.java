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
package example.tck;

import graphql.GraphQL;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.language.ObjectTypeExtensionDefinition;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Order;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.customizer.GraphQLBuilderCustomizer;
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer;
import io.micronaut.graphql.tools.customizer.GraphQLSchemaCustomizer;
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer;
import jakarta.inject.Singleton;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The fixtures of the TCK scenario {@code customizer-order}: several customizer beans of each type, declared in a different
 * order than their {@code @Order}, that each record their call. Every customizer runs, lowest order first.
 */
public final class CustomizerOrderScenario {

    private static final String SCENARIO = "customizer-order";

    private CustomizerOrderScenario() {
    }

    @Singleton
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class Calls {
        final List<String> names = new CopyOnWriteArrayList<>();

        List<String> with(String prefix) {
            return names.stream().filter(name -> name.startsWith(prefix)).toList();
        }
    }

    static GraphQLSchema describe(Calls calls, GraphQLSchema schema, String name) {
        calls.names.add("schema-" + name);
        return schema.transform(builder -> builder.description(schema.getDescription() == null ? name : schema.getDescription() + "," + name));
    }

    static List<GraphQLError> trace(Calls calls, List<GraphQLError> errors, String name) {
        calls.names.add("errors-" + name);
        return errors.stream().map(error -> {
            Map<String, Object> extensions = new LinkedHashMap<>(error.getExtensions() == null ? Map.of() : error.getExtensions());
            Object previous = extensions.get("trace");
            extensions.put("trace", previous == null ? name : previous + "," + name);
            return (GraphQLError) GraphqlErrorBuilder.newError()
                    .message(error.getMessage()).path(error.getPath()).locations(error.getLocations())
                    .errorType(error.getErrorType()).extensions(extensions).build();
        }).toList();
    }

    @Singleton
    @Order(30)
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class HighSchema implements GraphQLSchemaCustomizer {
        private final Calls calls;

        public HighSchema(Calls calls) {
            this.calls = calls;
        }

        @Override
        public GraphQLSchema customize(GraphQLSchema schema) {
            return describe(calls, schema, "high");
        }
    }

    @Singleton
    @Order(10)
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class LowSchema implements GraphQLSchemaCustomizer {
        private final Calls calls;

        public LowSchema(Calls calls) {
            this.calls = calls;
        }

        @Override
        public GraphQLSchema customize(GraphQLSchema schema) {
            return describe(calls, schema, "low");
        }
    }

    @Singleton
    @Order(20)
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class MiddleSchema implements GraphQLSchemaCustomizer {
        private final Calls calls;

        public MiddleSchema(Calls calls) {
            this.calls = calls;
        }

        @Override
        public GraphQLSchema customize(GraphQLSchema schema) {
            return describe(calls, schema, "middle");
        }
    }

    @Singleton
    @Order(3)
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class HighErrors implements GraphQLErrorsCustomizer {
        private final Calls calls;

        public HighErrors(Calls calls) {
            this.calls = calls;
        }

        @Override
        public List<GraphQLError> customize(List<GraphQLError> errors) {
            return trace(calls, errors, "high");
        }
    }

    @Singleton
    @Order(1)
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class LowErrors implements GraphQLErrorsCustomizer {
        private final Calls calls;

        public LowErrors(Calls calls) {
            this.calls = calls;
        }

        @Override
        public List<GraphQLError> customize(List<GraphQLError> errors) {
            return trace(calls, errors, "low");
        }
    }

    @Singleton
    @Order(2)
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class MiddleErrors implements GraphQLErrorsCustomizer {
        private final Calls calls;

        public MiddleErrors(Calls calls) {
            this.calls = calls;
        }

        @Override
        public List<GraphQLError> customize(List<GraphQLError> errors) {
            return trace(calls, errors, "middle");
        }
    }

    @Singleton
    @Order(2)
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class SecondRegistry implements GraphQLTypeDefinitionRegistryCustomizer {
        private final Calls calls;

        public SecondRegistry(Calls calls) {
            this.calls = calls;
        }

        @Override
        public void customize(TypeDefinitionRegistry registry) {
            calls.names.add("registry-second");
            boolean sawFirst = registry.objectTypeExtensions().getOrDefault("Query", List.<ObjectTypeExtensionDefinition>of()).stream()
                    .anyMatch(extension -> extension.getFieldDefinitions().stream().anyMatch(field -> field.getName().equals("orderFirst")));
            if (sawFirst) {
                calls.names.add("registry-second-saw-first");
            }
            registry.merge(new SchemaParser().parse("extend type Query { orderSecond: String }"));
        }
    }

    @Singleton
    @Order(1)
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class FirstRegistry implements GraphQLTypeDefinitionRegistryCustomizer {
        private final Calls calls;

        public FirstRegistry(Calls calls) {
            this.calls = calls;
        }

        @Override
        public void customize(TypeDefinitionRegistry registry) {
            calls.names.add("registry-first");
            registry.merge(new SchemaParser().parse("extend type Query { orderFirst: String }"));
        }
    }

    @Singleton
    @Order(2)
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class SecondBuilder implements GraphQLBuilderCustomizer {
        private final Calls calls;

        public SecondBuilder(Calls calls) {
            this.calls = calls;
        }

        @Override
        public void customize(GraphQL.Builder builder) {
            calls.names.add("builder-second");
        }
    }

    @Singleton
    @Order(1)
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class FirstBuilder implements GraphQLBuilderCustomizer {
        private final Calls calls;

        public FirstBuilder(Calls calls) {
            this.calls = calls;
        }

        @Override
        public void customize(GraphQL.Builder builder) {
            calls.names.add("builder-first");
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class Queries {
        private final Calls calls;

        public Queries(Calls calls) {
            this.calls = calls;
        }

        public List<String> orderSchemaCalls() {
            return calls.with("schema-");
        }

        public List<String> orderRegistryCalls() {
            return calls.with("registry-");
        }

        public List<String> orderBuilderCalls() {
            return calls.with("builder-");
        }

        public String orderBoom() {
            throw new IllegalStateException("boom");
        }

        public String orderFirst() {
            return "first";
        }

        public String orderSecond() {
            return "second";
        }
    }
}
