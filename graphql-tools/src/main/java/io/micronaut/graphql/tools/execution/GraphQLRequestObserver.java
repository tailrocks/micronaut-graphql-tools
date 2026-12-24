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

import graphql.ExecutionResult;
import graphql.GraphQLContext;
import io.micronaut.core.annotation.Experimental;
import io.micronaut.core.annotation.Nullable;

/**
 * Observes one request: {@link #start} when the execution begins, {@link #operationStarted} when its operation is known and
 * about to run, {@link #dispatched} when the synchronous part of the operation is over, and {@link #end} with the result.
 *
 * <p>Every bean of this type is called for each execution, next to the observers that the metrics and tracing modules
 * contribute. The library adds one {@code Instrumentation} for all of them, and nothing at field level, so an observer costs
 * nothing per field. The observers are called in the order of {@link io.micronaut.core.annotation.Order @Order} on the bean
 * class, lowest first, for {@code start} and {@code operationStarted}; {@code dispatched} runs in the opposite order, so that
 * an observer that installs something on the thread in {@code operationStarted} finds it nested the same way when it
 * removes it. {@code end} runs in the order of {@code start}.</p>
 *
 * <p>The <em>token</em> is what {@code start} returns: it goes back to every later call of the same request on the same
 * observer, so that an observer keeps no per-request state of its own. It is opaque to the library and may be any object, or
 * {@code null}. An observer should not throw, but one that does cannot hurt the request:
 * the library catches what it throws, logs it at warn level with the class of the observer (the stack trace once for each
 * observer class and step, then one line for each later failure), and goes on. The request still
 * answers as it would without the observer, and every other observer still gets all of its calls. When {@code start} threw,
 * the library makes no later call to that observer for the request, since there is no token to pass. An observer that
 * installs something for the thread in {@code operationStarted} and then throws gets its {@code dispatched} call all the same, so
 * that it can remove it.</p>
 *
 * <p>When {@code micronaut.graphql.tools.execution.timeout} ends an operation before it has started, for example while it waits
 * for a thread, the observer gets it as a rejected one: {@code start}, then {@code end} with a null operation type and the
 * timeout result. When the timeout ends a running operation, {@code end} runs at that moment, once, with
 * the timeout result, also while a resolver still blocks. It then runs on another thread than the operation and can run before
 * {@code dispatched}, which still runs on the thread of the operation.</p>
 *
 * <p>{@code start} and {@code end} run on the thread that starts and completes the execution, which can differ.
 * {@code operationStarted} and {@code dispatched} run on the thread that runs the operation. A subscription is observed until
 * its stream is set up, not until it completes.</p>
 *
 * <p>An operation that the executor of the operations rejects ({@code EXECUTION_REJECTED}) never reaches graphql-java and is
 * observed all the same: {@code start}, then {@code end} with a null operation type, the operation name of the request, the
 * rejection as the result and no failure. Both run on the thread that the executor refused, which can be the one that receives
 * the requests. The contributors do not run for it, so its context has none of their entries.</p>
 *
 * <p>No observer is called for a request that is otherwise answered before graphql-java starts: one that a
 * {@code GraphQLContextContributor} or a {@code GraphQLExecutionInputContributor} rejects, a refused persisted query or a failed
 * lookup of one, a {@code GraphQLExecutionInputCustomizer} that fails, a cancellation before the start, an executor
 * whose {@code execute} fails with anything but a {@code RejectedExecutionException}, a WebSocket operation past the limit of
 * its connection, and a request that the transport refuses.</p>
 *
 * <p>A test observes a request with the observer as a bean of the test application
 * and reads what it recorded, with no access to the library's internal types.</p>
 */
@Experimental
public interface GraphQLRequestObserver {

    /**
     * @param context the GraphQL context of the execution
     * @return the token of this request, passed back to the later calls
     */
    @Nullable
    Object start(GraphQLContext context);

    /**
     * Called on the thread that runs the operation, after parsing and validation and before the first field. The
     * observer may install something for the thread here; it removes it in {@link #dispatched}, on the same thread.
     *
     * @param token         what {@link #start} returned
     * @param context       the GraphQL context of the execution
     * @param operationName the name of the operation, or null for an anonymous one
     * @param operationType {@code query}, {@code mutation} or {@code subscription}
     */
    default void operationStarted(@Nullable Object token, GraphQLContext context, @Nullable String operationName,
                                  String operationType) {
    }

    /**
     * Called on the thread of {@link #operationStarted}, when the operation returned its future: the fields that wait for a value
     * continue later, on whichever thread completes them.
     *
     * @param token what {@link #start} returned
     */
    default void dispatched(@Nullable Object token) {
    }

    /**
     * Called once for each request, also when the operation was never reached.
     *
     * @param token         what {@link #start} returned
     * @param operationName the name of the operation, or null for an anonymous one
     * @param operationType {@code query}, {@code mutation} or {@code subscription}, or null when the operation was never reached
     * @param result        the result, null when the execution failed
     * @param failure       the failure, null when there is a result
     * @param context       the GraphQL context of the execution
     */
    void end(@Nullable Object token, @Nullable String operationName, @Nullable String operationType,
             @Nullable ExecutionResult result, @Nullable Throwable failure, GraphQLContext context);

}
