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
package example.replaced;

import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;

@Factory
public class ReplacedEngineFactory {

    /**
     * Not the environment of {@link ReplacedBeansFactory#ENGINE}: that factory brings its own schema and engine, so
     * activating both in one context makes the {@code GraphQL} bean ambiguous.
     */
    public static final String ENGINE = "replaced-engine-on-library-schema";

    @Requires(env = ENGINE)
    @Bean
    @Singleton
    GraphQL applicationEngine(GraphQLSchema schema) {
        return GraphQL.newGraphQL(schema).build();
    }

}
