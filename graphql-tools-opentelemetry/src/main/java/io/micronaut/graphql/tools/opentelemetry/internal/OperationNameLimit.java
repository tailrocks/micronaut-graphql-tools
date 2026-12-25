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
package io.micronaut.graphql.tools.opentelemetry.internal;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;

/**
 * The length that a span holds of an operation name, which a client picks. A class of its own, because the client span uses it
 * in an application without the server.
 */
@Internal
final class OperationNameLimit {

    private static final int MAX_LENGTH = 256;

    private OperationNameLimit() {
    }

    @Nullable
    static String cut(@Nullable String operationName) {
        return operationName != null && operationName.length() > MAX_LENGTH ? operationName.substring(0, MAX_LENGTH) : operationName;
    }

}
