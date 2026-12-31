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
package io.micronaut.graphql.tools.internal.ws;

import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.context.BeanContext;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.internal.execution.LibraryGraphQLInvocation;
import io.micronaut.graphql.tools.websocket.GraphQLConnectionInterceptor;
import io.micronaut.graphql.tools.websocket.GraphQLConnectionRequest;
import io.micronaut.graphql.tools.websocket.GraphQLConnectionResult;
import io.micronaut.http.HttpRequest;
import io.micronaut.scheduling.executor.ExecutorSelector;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Asks the {@link GraphQLConnectionInterceptor} beans whether a connection is accepted, for every WebSocket sub-protocol of the
 * library: the payload of {@code connection_init} is the same for {@code graphql-transport-ws} and for the deprecated Apollo
 * protocol, so the interceptors, their order, their executor and their failure handling are one.
 */
@Internal
final class ConnectionInterceptors {

    private static final Logger LOG = LoggerFactory.getLogger(ConnectionInterceptors.class);

    private final List<GraphQLConnectionInterceptor> interceptors;
    private final @Nullable Executor executor;

    ConnectionInterceptors(List<GraphQLConnectionInterceptor> interceptors, GraphQLInvocation invocation,
                           GraphQLToolsConfiguration toolsConfiguration, ExecutorSelector executorSelector, BeanContext beanContext) {
        this.interceptors = interceptors;
        // the interceptors may block, so they run on the execution executor whichever invocation the application uses
        this.executor = invocation instanceof LibraryGraphQLInvocation library ? library.executor()
                : LibraryGraphQLInvocation.resolveExecutor(toolsConfiguration.getExecution().getExecutor(), executorSelector, beanContext);
    }

    /**
     * @return the execution executor, where blocking work of a connection runs; {@code null} for {@code executor: none}, where it runs
     * on the calling thread
     */
    @Nullable Executor executor() {
        return executor;
    }

    /** @return whether a bean decides about the connections; without one every connection is accepted */
    boolean present() {
        return !interceptors.isEmpty();
    }

    /**
     * Asks the interceptors, in order, until one rejects. With none, the decision is made at once on the calling thread; otherwise on
     * the execution executor, where an interceptor may block. A rejection is a decision, and so is an interceptor that throws an
     * exception; whatever else goes wrong, in an interceptor or in {@code decision}, is a failure, so a caller that waits for the
     * decision is always told how it ended, unless an interceptor never returns.
     *
     * @param payload        the payload of {@code connection_init}
     * @param upgradeRequest the request that upgraded the connection
     * @param decision       receives the decision: the merged attributes of an acceptance, or the first rejection
     * @param busy           runs when the executor refused the task, so no decision was made
     * @param failure        receives the {@link Throwable} that kept the decision from being made or handled, an {@link Error} included
     */
    void decide(Map<String, Object> payload, HttpRequest<?> upgradeRequest, Consumer<GraphQLConnectionResult> decision, Runnable busy,
                Consumer<Throwable> failure) {
        if (interceptors.isEmpty()) {
            settle(GraphQLConnectionResult::accept, decision, failure);
            return;
        }
        GraphQLConnectionRequest request = new GraphQLConnectionRequest(payload, upgradeRequest);
        Runnable intercept = () -> settle(() -> intercept(request), decision, failure);
        Executor target = executor;
        if (target == null) {
            intercept.run();
            return;
        }
        try {
            target.execute(intercept);
        } catch (RejectedExecutionException e) {
            LOG.warn("The executor rejected the interceptors of a connection: {}", e.getClass().getName());
            busy.run();
        } catch (RuntimeException e) {
            fail(failure, e);
        }
    }

    /** Makes the decision and hands it over; an {@link Error} of an interceptor is caught here too, so the decision always ends; a {@link VirtualMachineError} is then rethrown to the thread that runs the decision (the executor's, or the caller's with no executor), once the failure callback ran. */
    private static void settle(Supplier<GraphQLConnectionResult> result, Consumer<GraphQLConnectionResult> decision, Consumer<Throwable> failure) {
        try {
            decision.accept(result.get());
        } catch (Throwable t) {
            fail(failure, t);
            if (t instanceof VirtualMachineError error) {
                throw error;
            }
        }
    }

    private static void fail(Consumer<Throwable> failure, Throwable cause) {
        LOG.warn("The interceptors of a connection could not decide: {}", cause.getClass().getName());
        failure.accept(cause);
    }

    private GraphQLConnectionResult intercept(GraphQLConnectionRequest request) {
        Map<String, Object> attributes = new LinkedHashMap<>();
        try {
            for (GraphQLConnectionInterceptor interceptor : interceptors) {
                GraphQLConnectionResult result = interceptor.intercept(request);
                if (!result.isAccepted()) {
                    return result;
                }
                attributes.putAll(result.getAttributes());
            }
        } catch (RuntimeException e) {
            LOG.warn("A GraphQLConnectionInterceptor failed, so the connection is rejected: {}", e.getClass().getName());
            return GraphQLConnectionResult.reject();
        }
        return GraphQLConnectionResult.accept(attributes);
    }
}
