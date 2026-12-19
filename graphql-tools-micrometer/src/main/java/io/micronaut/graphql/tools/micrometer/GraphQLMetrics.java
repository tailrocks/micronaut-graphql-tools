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
package io.micronaut.graphql.tools.micrometer;

/**
 * The names of the meters and tags that the module records. The attributes of its spans are the OpenTelemetry GraphQL
 * semantic-convention names, which the guide lists.
 */
public final class GraphQLMetrics {

    /** The timer of one server request, from the start of execution to its result. */
    public static final String REQUEST_TIMER = "graphql.request";

    /** The timer of one GraphQL client call, from dispatch through response classification. */
    public static final String CLIENT_REQUEST_TIMER = "graphql.client.requests";

    /**
     * The tag of {@link #REQUEST_TIMER} and {@link #CLIENT_REQUEST_TIMER} that holds the operation name. The module keeps at most
     * {@code micronaut.metrics.binders.graphql.max-operations} distinct names per timer; the rest are recorded as
     * {@link #OTHER_OPERATION}. An operation with no name is recorded as {@link #ANONYMOUS_OPERATION}.
     */
    public static final String OPERATION_TAG = "operation";

    /** The tag of {@link #CLIENT_REQUEST_TIMER} that holds {@code query} or {@code mutation}. */
    public static final String OPERATION_TYPE_TAG = "type";

    /** The tag of {@link #REQUEST_TIMER} and {@link #CLIENT_REQUEST_TIMER} that holds {@link #SUCCESS} or {@link #ERROR}. */
    public static final String OUTCOME_TAG = "outcome";

    /** The value of {@link #OUTCOME_TAG} for a request or client call that succeeds without GraphQL errors. */
    public static final String SUCCESS = "success";

    /** The value of {@link #OUTCOME_TAG} for a request or client call that fails or returns GraphQL errors. */
    public static final String ERROR = "error";

    /** The value of {@link #OPERATION_TAG} for an operation that has no name. */
    public static final String ANONYMOUS_OPERATION = "anonymous";

    /** The value of {@link #OPERATION_TAG} for an operation name beyond the cap. */
    public static final String OTHER_OPERATION = "other";

    /**
     * The counter of the batches that the DataLoader of a batch loader bean dispatched. It exists only when
     * {@code micronaut.graphql.tools.execution.data-loader-statistics} is {@code true}.
     */
    public static final String DATA_LOADER_BATCHES = "graphql.dataloader.batches";

    /** The counter of the keys that those batches loaded. */
    public static final String DATA_LOADER_BATCH_KEYS = "graphql.dataloader.batch.keys";

    /**
     * The timer of the batches that the DataLoader of a batch loader bean ran, tagged {@link #LOADER_TAG} and
     * {@link #OUTCOME_TAG} ({@link #SUCCESS} or {@link #ERROR}). A batch is timed until its result is ready. It exists only
     * when {@code micronaut.graphql.tools.execution.data-loader-timing} is {@code true}.
     */
    public static final String DATA_LOADER_BATCH_DURATION = "graphql.dataloader.batch.duration";

    /** The tag of the DataLoader meters that holds the name of the batch loader bean. */
    public static final String LOADER_TAG = "loader";

    /**
     * The counter of every distinct key of a call that looked up the cache shared between executions, whether it was a hit, a join or a
     * miss, tagged {@link #LOADER_TAG} and {@link #RESULT_TAG}. It exists for a loader with a shared cache, unless
     * {@code micronaut.metrics.binders.graphql.shared-cache.enabled} is {@code false}.
     */
    public static final String DATA_LOADER_CACHE_LOOKUPS = "graphql.dataloader.cache.lookups";

    /** The counter of the entries that left the shared cache, tagged {@link #LOADER_TAG} and {@link #CAUSE_TAG}. */
    public static final String DATA_LOADER_CACHE_EVICTIONS = "graphql.dataloader.cache.evictions";

    /** The tag of {@link #DATA_LOADER_CACHE_LOOKUPS} that holds {@link #RESULT_HIT}, {@link #RESULT_JOIN} or {@link #RESULT_MISS}. */
    public static final String RESULT_TAG = "result";

    /** The value of {@link #RESULT_TAG} for a key that the cache held. */
    public static final String RESULT_HIT = "hit";

    /** The value of {@link #RESULT_TAG} for a key that another execution is loading, so the lookup waits for that load. */
    public static final String RESULT_JOIN = "join";

    /** The value of {@link #RESULT_TAG} for a key that the lookup loads with the batch function of the loader. */
    public static final String RESULT_MISS = "miss";

    /** The tag of {@link #DATA_LOADER_CACHE_EVICTIONS} that holds {@link #CAUSE_SIZE} or {@link #CAUSE_EXPIRED}. */
    public static final String CAUSE_TAG = "cause";

    /** The value of {@link #CAUSE_TAG} for an entry that left the cache because it was over its maximum size. */
    public static final String CAUSE_SIZE = "size";

    /**
     * The value of {@link #CAUSE_TAG} for an entry that was dropped because its time to live had passed. Expiry is lazy: an entry
     * counts when a later lookup finds it stale, and that key also counts as a miss of the lookup. One that is never looked up again leaves
     * as a size eviction, or stays.
     */
    public static final String CAUSE_EXPIRED = "expired";

    private GraphQLMetrics() {
    }

}
