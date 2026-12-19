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
package example.executioninput;

import graphql.ExecutionInput;
import graphql.execution.ExecutionId;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.idl.SchemaParser;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer;
import io.micronaut.graphql.tools.execution.GraphQLExecutionInputContributor;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import jakarta.inject.Singleton;

import java.util.Locale;

// A GraphQLExecutionInputContributor that sets the locale, the execution id and the root of each execution (#1790), and the
// resolvers that read them back from the DataFetchingEnvironment.
@Factory
public class ExecutionInputFixtures {

    public static final String ENVIRONMENT = "execution-input-contributor";

    @Bean
    @Singleton
    @Requires(env = ENVIRONMENT)
    GraphQLTypeDefinitionRegistryCustomizer schema() {
        return registry -> registry.merge(new SchemaParser().parse(
                "extend type Query { inputLocale: String inputExecutionId: String inputRoot: String }\n"));
    }

    @Singleton
    @Requires(env = ENVIRONMENT)
    public static class CorrelationContributor implements GraphQLExecutionInputContributor {

        @Override
        public ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            String correlation = request.getHttpRequest() == null ? null : request.getHttpRequest().getHeaders().get("X-Correlation-Id");
            return input.transform(builder -> builder
                    .locale(Locale.CANADA_FRENCH)
                    .executionId(ExecutionId.from(correlation == null ? "none" : correlation))
                    .root("root-" + request.getTransport()));
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(env = ENVIRONMENT)
    public static class InputQueries {

        public String inputLocale(DataFetchingEnvironment environment) {
            return environment.getLocale().toLanguageTag();
        }

        public String inputExecutionId(DataFetchingEnvironment environment) {
            return environment.getExecutionId().toString();
        }

        public String inputRoot(DataFetchingEnvironment environment) {
            return environment.getRoot();
        }
    }
}
