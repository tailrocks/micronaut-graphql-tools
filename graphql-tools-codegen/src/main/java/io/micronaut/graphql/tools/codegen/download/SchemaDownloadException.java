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
package io.micronaut.graphql.tools.codegen.download;

/**
 * A schema download that failed: the request is invalid, the endpoint cannot be reached, the server answered with an error or
 * without a schema, or the file cannot be written. The message says what to change and never holds a header value of four or more
 * characters. It names the endpoint as its origin followed by {@code (path not shown)} and never shows the path, which can be a
 * capability URL with a token in it; a text of the server that echoes the path has its segments of eight or more characters replaced. When
 * the request carries a secret (a header value of four or more characters, a query, or a path segment of eight or more characters), it
 * also holds no excerpt of the body of the answer, only its status and content type.
 */
public final class SchemaDownloadException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message the message, which names the endpoint as its origin only, never its path, and holds no header value of four or more characters
     */
    public SchemaDownloadException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a cause.
     *
     * @param message the message, which names the endpoint as its origin only, never its path, and holds no header value of four or more characters
     * @param cause   the cause
     */
    public SchemaDownloadException(String message, Throwable cause) {
        super(message, cause);
    }
}
