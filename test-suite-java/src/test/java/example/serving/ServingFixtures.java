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
package example.serving;

import graphql.schema.idl.SchemaParser;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer;
import jakarta.inject.Singleton;

// The environment of the opt-ins for serving requests.
@Factory
public class ServingFixtures {

    public static final String SERVING_OPTIONS = "serving-options";

    @Bean
    @Singleton
    @Requires(env = SERVING_OPTIONS)
    GraphQLTypeDefinitionRegistryCustomizer servingSchema() {
        return registry -> registry.merge(new SchemaParser().parse("extend type Query { servingHello: String! }\n"));
    }

    @Bean
    @Singleton
    @Requires(env = SERVING_OPTIONS)
    SimpleMeterRegistry servingMeters() {
        return new SimpleMeterRegistry();
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(env = SERVING_OPTIONS)
    public static class Queries {

        public String servingHello() {
            return "hello";
        }
    }
}
