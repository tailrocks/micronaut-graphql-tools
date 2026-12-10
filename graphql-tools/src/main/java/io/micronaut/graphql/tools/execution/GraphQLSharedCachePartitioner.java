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
package io.micronaut.graphql.tools.execution;

import io.micronaut.core.annotation.NonNull;

/**
 * Names the partition of an execution for a shared batch loader cache with the {@code partitioned} scope (see
 * {@code micronaut.graphql.tools.execution.shared-data-loaders}). The cache of such a loader is split by partition: a value that
 * an execution of one partition loaded is never handed to an execution of another. The usual partition is a tenant.
 *
 * <p>Register exactly one bean of this type. The startup fails with {@code [shared-data-loader-partitioner]} when a loader has the
 * {@code partitioned} scope and the application has none, or more than one. A bean of this type does nothing for a loader with
 * the {@code global} scope.</p>
 *
 * <p>The library calls {@link #partition(GraphQLExecutionRequest)} at most once for each execution, when the first
 * partitioned loader of the execution is created, on the thread that creates it, which may be an event loop thread. It must be quick and must not
 * block. The result must be non-null and must have a stable {@code equals} and {@code hashCode}, and must be immutable,
 * such as a string, a number or a record. It is part of the key of every value the execution reads or writes. A partitioner
 * that throws, or returns {@code null}, fails the loader of that execution, so no value reaches the shared cache of another
 * partition: the execution is never moved to a cache that every caller shares.</p>
 *
 * <p>Derive the partition from something the caller cannot choose, such as the authenticated principal, and never from a
 * header or an argument that the client sets freely. A partition is a boundary between tenants, not between users with
 * different permissions: a value loaded by a privileged caller is served to every other caller of the same partition.</p>
 */
@FunctionalInterface
public interface GraphQLSharedCachePartitioner {

    /**
     * @param request the execution that creates its first partitioned loader
     * @return the partition of the execution, never null
     */
    @NonNull
    Object partition(@NonNull GraphQLExecutionRequest request);

}
