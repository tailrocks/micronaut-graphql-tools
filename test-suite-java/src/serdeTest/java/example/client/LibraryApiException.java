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
package example.client;

import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.GraphQLError;

import java.util.List;

/**
 * The exception of the application that wraps a failed GraphQL call: it holds what the application chose to keep of the errors.
 */
// tag::exception[]
public class LibraryApiException extends RuntimeException {

    private final int status;
    private final List<GraphQLError> errors;
    private final transient Object partialData;

    public LibraryApiException(int status, List<GraphQLError> errors, @Nullable Object partialData) {
        super(errors.get(0).message());
        this.status = status;
        this.errors = errors;
        this.partialData = partialData;
    }

    public LibraryApiException(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.errors = List.of();
        this.partialData = null;
    }

    public int status() {
        return status;
    }

    public List<GraphQLError> errors() {
        return errors;
    }

    @Nullable
    public Object partialData() {
        return partialData;
    }

}
// end::exception[]
