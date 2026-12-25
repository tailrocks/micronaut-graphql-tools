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
package io.micronaut.graphql.tools.internal.protection;

import io.micronaut.core.annotation.Internal;

/**
 * Raised before the execution when a {@code GET} request, or an operation of the deprecated Apollo WebSocket protocol, selects a
 * mutation. The HTTP endpoint answers the first with {@code 405} and {@code Allow: POST}; the Apollo handler answers the second with an
 * {@code error} message. It carries no stack trace: it is a response, not a failure.
 */
@Internal
public final class MutationOverGetException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * @param operationName the name of the mutation, or null when it is anonymous
     */
    public MutationOverGetException(String operationName) {
        this(operationName, "GET");
    }

    private MutationOverGetException(String operationName, String over) {
        super((operationName == null ? "A mutation" : "The mutation '" + cut(operationName) + "'")
                + " cannot be executed over " + over + ". Send it with POST.", null, false, false);
    }

    /**
     * @param operationName the name of the mutation, or null when it is anonymous
     * @return the refusal of a mutation over the Apollo WebSocket protocol
     */
    public static MutationOverGetException overApollo(String operationName) {
        return new MutationOverGetException(operationName, "the Apollo protocol");
    }

    private static String cut(String operationName) {
        return operationName.length() > 256 ? operationName.substring(0, 256) : operationName;
    }
}
