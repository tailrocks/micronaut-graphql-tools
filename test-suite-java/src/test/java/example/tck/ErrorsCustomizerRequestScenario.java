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

import graphql.ExecutionInput;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer;
import io.micronaut.graphql.tools.execution.GraphQLExecutionInputContributor;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import io.micronaut.http.HttpRequest;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The fixtures of the TCK scenario {@code errors-customizer-request}: a {@link GraphQLErrorsCustomizer} that overrides the form with
 * the request redacts the errors of an operation without a principal, and writes the operation name, the locale and the transport
 * that it received. A {@link GraphQLExecutionInputContributor} sets the locale from the {@code Accept-Language} header.
 */
public final class ErrorsCustomizerRequestScenario {

    private ErrorsCustomizerRequestScenario() {
    }

    @Requires(property = "tck.scenario", value = "errors-customizer-request")
    // tag::request-customizer[]
    @Singleton
    public static class AnonymousRedactor implements GraphQLErrorsCustomizer {
        @Override
        public List<GraphQLError> customize(List<GraphQLError> errors) {
            return errors;
        }

        @Override
        public List<GraphQLError> customize(List<GraphQLError> errors, GraphQLExecutionRequest request) {
            HttpRequest<?> http = request.getHttpRequest();
            if (http != null && http.getUserPrincipal().isPresent()) {
                return errors;
            }
            String operation = request.getExecutionInput().getOperationName();
            Locale locale = request.getExecutionInput().getLocale();
            return errors.stream().map(error -> (GraphQLError) GraphqlErrorBuilder.newError()
                    .message("The operation " + operation + " failed.")
                    .path(error.getPath()).locations(error.getLocations())
                    .extensions(Map.of("transport", request.getTransport().name(), "locale", locale.toLanguageTag()))
                    .build()).toList();
        }
    }
    // end::request-customizer[]

    @Singleton
    @Requires(property = "tck.scenario", value = "errors-customizer-request")
    public static class LocaleFromHeader implements GraphQLExecutionInputContributor {
        @Override
        public ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            HttpRequest<?> http = request.getHttpRequest();
            String tag = http == null ? null : http.getHeaders().get("Accept-Language");
            return tag == null ? input : input.transform(builder -> builder.locale(Locale.forLanguageTag(tag)));
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "tck.scenario", value = "errors-customizer-request")
    public static class Queries {

        public String erBoom() {
            throw new IllegalStateException("secret detail");
        }

        public String erOther() {
            return "other";
        }
    }

}
