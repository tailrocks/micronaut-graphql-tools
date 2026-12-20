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
package example.persistedqueries;

import graphql.schema.idl.SchemaParser;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer;
import io.micronaut.graphql.tools.execution.PersistedQueryStore;
import jakarta.inject.Singleton;

import java.util.Map;

// An application with one query, and, in the environment of the store, a PersistedQueryStore bean that holds the documents of an
// allow-list (#1839).
@Factory
public class PersistedQueryFixtures {

    public static final String ENVIRONMENT = "persisted-queries";
    public static final String STORE_ENVIRONMENT = "persisted-queries-store";

    @Bean
    @Singleton
    @Requires(env = ENVIRONMENT)
    GraphQLTypeDefinitionRegistryCustomizer schema() {
        return registry -> registry.merge(new SchemaParser().parse("extend type Query { persistedHello: String }\n"));
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(env = ENVIRONMENT)
    public static class PersistedQueries {

        public String persistedHello() {
            return "world";
        }
    }

    // tag::store[]
    @Singleton
    @Requires(env = STORE_ENVIRONMENT)
    public static class TrustedDocuments implements PersistedQueryStore {

        // the SHA-256 of the text, as lower-case hexadecimal, is the key; a generated manifest of a client build is the usual source
        private final Map<String, String> documents = Map.of(
                "29be089d0cfd58a9272f0238f0291483cf579fb0271a535a173fdf64787e9f41", "{ persistedHello }");

        @Override
        public String find(String hash) {
            return documents.get(hash);
        }
    }
    // end::store[]
}
