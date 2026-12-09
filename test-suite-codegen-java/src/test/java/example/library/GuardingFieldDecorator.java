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
package example.library;

import graphql.GraphqlErrorException;
import graphql.schema.DataFetcher;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.execution.FieldDescriptor;
import io.micronaut.graphql.tools.execution.GraphQLFieldFetcherDecorator;
import jakarta.inject.Singleton;

import java.util.Set;

/** Test-only guard over one generated resolver field and one generated property field: rejects a request without the context key. */
@Singleton
@Requires(property = "test.generated-bindings.guard", value = "true")
final class GuardingFieldDecorator implements GraphQLFieldFetcherDecorator {

    static final String AUTHORIZED = "authorized";
    private static final Set<String> GUARDED = Set.of("Book.summary", "Book.title");

    @Override
    public boolean decoratesFieldsWithoutArguments() {
        return true;
    }

    @Override
    public boolean decoratesTrivialFields() {
        return true;
    }

    @Override
    public DataFetcher<Object> decorate(FieldDescriptor field, DataFetcher<Object> fetcher) {
        if (!GUARDED.contains(field.coordinates().toString())) {
            return fetcher;
        }
        return environment -> {
            if (!Boolean.TRUE.equals(environment.getGraphQlContext().get(AUTHORIZED))) {
                throw GraphqlErrorException.newErrorException().message("UNAUTHENTICATED").build();
            }
            return fetcher.get(environment);
        };
    }
}
