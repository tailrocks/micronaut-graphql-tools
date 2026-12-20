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
package io.micronaut.graphql.tools.internal.http;

import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;

import java.util.Map;

/**
 * The invocation data of a request that carries {@code extensions}: the transport's data type has no slot for them, so
 * this subtype adds one. The transports use it only for a request whose extensions are not empty; the library's
 * invocation sets them on the {@code ExecutionInput}. An invocation of the application that replaces the library's one
 * receives it as a plain {@link GraphQLInvocationData}.
 */
@Internal
public final class ExtensionsInvocationData extends GraphQLInvocationData {

    private final Map<String, Object> extensions;

    /**
     * @param query         the document
     * @param operationName the name of the operation to run, or null
     * @param variables     the variables, or null
     * @param extensions    the request extensions, not empty
     */
    public ExtensionsInvocationData(String query, @Nullable String operationName, @Nullable Map<String, Object> variables,
                                    Map<String, Object> extensions) {
        super(query, operationName, variables);
        this.extensions = extensions;
    }

    /**
     * @return the request extensions
     */
    public Map<String, Object> getExtensions() {
        return extensions;
    }

}
