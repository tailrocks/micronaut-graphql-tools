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

import graphql.ErrorType;
import graphql.GraphQLError;
import graphql.language.SourceLocation;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.binding.BindingCode;

import java.util.List;
import java.util.Map;

/**
 * The partitioner of an application could not name the partition of an execution: it threw, or returned {@code null}. The loader of
 * that execution is not created, and the field that asked for it fails, so no execution uses a cache that is not its own.
 *
 * <p>The exception is the error that the client gets, whichever way the loader was asked for (a {@code DataLoader} parameter, the
 * {@code DataFetchingEnvironment}, or a context contributor): it carries the code {@code SHARED_CACHE_PARTITION_UNAVAILABLE} and a
 * generic message. The partitioner and the cause are logged where the failure is found and are only the cause of this exception,
 * which the exception handler does not send.</p>
 */
@Internal
public final class SharedPartitionException extends RuntimeException implements GraphQLError {

    private static final String MESSAGE = BindingCode.SHARED_DATA_LOADER_PARTITIONER.tag(
            "The shared DataLoader cache is unavailable: the partition of this execution could not be named.");

    private static final Map<String, Object> EXTENSIONS = Map.of("code", "SHARED_CACHE_PARTITION_UNAVAILABLE");

    public SharedPartitionException(@Nullable Throwable cause) {
        super(MESSAGE, cause);
    }

    @Override
    @Nullable
    public List<SourceLocation> getLocations() {
        return null;
    }

    @Override
    public ErrorType getErrorType() {
        return ErrorType.DataFetchingException;
    }

    @Override
    public Map<String, Object> getExtensions() {
        return EXTENSIONS;
    }

}
