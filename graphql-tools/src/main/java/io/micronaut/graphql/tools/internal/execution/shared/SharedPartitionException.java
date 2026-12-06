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
package io.micronaut.graphql.tools.internal.execution.shared;

import io.micronaut.core.annotation.Internal;

/**
 * The partitioner of an application could not name the partition of an execution: it threw, or returned {@code null}. The loader of
 * that execution is not created, and the field that asked for it fails, so no execution uses a cache that is not its own. The message
 * names the partitioner and the cause for the log; the client gets a generic message.
 */
@Internal
public final class SharedPartitionException extends RuntimeException {

    public SharedPartitionException(String message, Throwable cause) {
        super(message, cause);
    }

    public SharedPartitionException(String message) {
        super(message);
    }

}
