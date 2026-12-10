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
package example.client

import groovy.transform.CompileStatic
import io.micronaut.core.annotation.Nullable
import io.micronaut.graphql.tools.client.GraphQLError

/**
 * The response class of the application: what its callers read where the old code read a response and its execution context.
 */
// tag::result[]
@CompileStatic
class LibraryResult<D> {

    final D data
    /** The errors of the response, {@code null} when there is none. */
    final List<GraphQLError> errors
    /** The status of the reply, read from {@code httpResponse()}. */
    final int status
    /** A header of the reply, read from {@code httpResponse()}. */
    final String contentType

    LibraryResult(@Nullable D data, @Nullable List<GraphQLError> errors, int status, @Nullable String contentType) {
        this.data = data
        this.errors = errors
        this.status = status
        this.contentType = contentType
    }

    boolean hasErrors() {
        errors != null
    }
}
// end::result[]
