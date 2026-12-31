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
package example.limits;

import graphql.Scalars;
import graphql.schema.GraphQLScalarType;
import graphql.schema.idl.SchemaParser;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer;
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping;
import jakarta.inject.Singleton;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

// The environment of the opt-ins of an application that moves from an older server: loosely read variables, a limit for
// the wait of an answer, and an Upload scalar of its own instead of the module's.
@Factory
public class LimitsFixtures {

    public static final String SERVER_LIMITS = "server-limits";

    @Bean
    @Singleton
    @Requires(env = SERVER_LIMITS)
    GraphQLTypeDefinitionRegistryCustomizer limitsSchema() {
        return registry -> registry.merge(new SchemaParser().parse(
                "scalar Upload\n"
                        + "extend type Query { looseEcho(count: Int!, flag: Boolean!): String! looseSlow: String looseFile(name: Upload!): String! }\n"));
    }

    @Bean
    @Singleton
    @Requires(env = SERVER_LIMITS)
    GraphQLScalarMapping uploadAsText() {
        return GraphQLScalarMapping.builder(GraphQLScalarType.newScalar(Scalars.GraphQLString).name("Upload").build())
                .inputClasses(String.class)
                .build();
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(env = SERVER_LIMITS)
    public static class Queries {

        public String looseEcho(int count, boolean flag) {
            return count + " " + flag;
        }

        public CompletionStage<String> looseSlow() {
            return new CompletableFuture<>();
        }

        public String looseFile(String name) {
            return name;
        }
    }
}
