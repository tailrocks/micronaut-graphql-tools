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
 * The response class of the application: what its callers read where the old code read a response and its execution context.
 *
 * @param <D> the type of the data
 */
// tag::result[]
public class LibraryResult<D> {

    private final D data;
    private final List<GraphQLError> errors;
    private final int status;
    private final String contentType;

    public LibraryResult(@Nullable D data, @Nullable List<GraphQLError> errors, int status, @Nullable String contentType) {
        this.data = data;
        this.errors = errors;
        this.status = status;
        this.contentType = contentType;
    }

    @Nullable
    public D data() {
        return data;
    }

    /** The errors of the response, {@code null} when there is none. */
    @Nullable
    public List<GraphQLError> errors() {
        return errors;
    }

    public boolean hasErrors() {
        return errors != null;
    }

    /** The status of the reply, read from {@code httpResponse()}. */
    public int status() {
        return status;
    }

    /** A header of the reply, read from {@code httpResponse()}. */
    @Nullable
    public String contentType() {
        return contentType;
    }

}
// end::result[]
