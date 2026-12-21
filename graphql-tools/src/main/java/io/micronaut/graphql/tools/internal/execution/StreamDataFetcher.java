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
package io.micronaut.graphql.tools.internal.execution;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.execution.DataFetcherExceptionHandler;
import graphql.execution.DataFetcherExceptionHandlerParameters;
import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.async.propagation.ReactivePropagation;
import io.micronaut.core.async.publisher.Publishers;
import io.micronaut.core.convert.ConversionService;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.WsConfiguration;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.WsConfiguration.OverflowPolicy;
import io.micronaut.graphql.tools.execution.GraphQLTransport;
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.Exceptions;
import reactor.core.publisher.BufferOverflowStrategy;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The fetcher of a root field of the subscription type. graphql-java resolves the selection set of every event on the
 * thread that delivers the event, and a source can deliver on an event-loop thread (a message client, a timer, a
 * WebSocket of its own) and without the request's context. The fetcher wraps the returned {@link Publisher} once for each
 * subscription: its events are moved to the executor that runs the operation (unless the operation runs on the calling
 * thread, {@code executor: none}), in order, and graphql-java receives them inside the propagated context that the
 * operation captured. Cancelling the subscription cancels the source and marks the execution cancelled. With a
 * {@link PendingEvents} bound, the events of a WebSocket operation are bounded first, right after the source.
 *
 * <p>The cost is the wrapper and one queue for each subscription, and one executor task for each burst of events, not for
 * each field. An execution that the library's invocation did not start passes through.</p>
 *
 * <p>An error that the publisher signals ends the stream with a {@link SubscriptionFailure}, which carries the errors that
 * the default error handler (the mappers and the generic error) made of the exception, so that a transport sends the
 * same errors as for a query. A transport that does not know the class sees the original exception.</p>
 */
@Internal
public final class StreamDataFetcher implements DataFetcher<Object> {

    private final DataFetcher<Object> delegate;
    private final ConversionService conversionService;
    @Nullable
    private final DataFetcherExceptionHandler errorHandler;
    @Nullable
    private final PendingEvents pendingEvents;

    /**
     * @param delegate          the fetcher that invokes the resolver method
     * @param conversionService converts a reactive type that is not a {@code Publisher} to one
     * @param errorHandler      makes the errors of an exception that the publisher signals, or null to pass it on as it is
     * @param pendingEvents     the bound of the events that wait for a client of a WebSocket connection, or null for none
     */
    public StreamDataFetcher(DataFetcher<Object> delegate, ConversionService conversionService,
                             @Nullable DataFetcherExceptionHandler errorHandler, @Nullable PendingEvents pendingEvents) {
        this.delegate = delegate;
        this.conversionService = conversionService;
        this.errorHandler = errorHandler;
        this.pendingEvents = pendingEvents;
    }

    @Override
    public Object get(DataFetchingEnvironment environment) throws Exception {
        ExecutionState state = ExecutionState.of(environment.getGraphQlContext());
        if (state != null) {
            state.markSubscription();
        }
        Object result = delegate.get(environment);
        if (result instanceof CompletionStage<?> stage) {
            // CompletionStage<Publisher<T>>: graphql-java unwraps the stage later, so the publisher is wrapped when it arrives
            return stage.thenApply(value -> wrap(value, state, environment));
        }
        return wrap(result, state, environment);
    }

    @SuppressWarnings("unchecked")
    private Object wrap(Object result, ExecutionState state, DataFetchingEnvironment environment) {
        Publisher<Object> publisher;
        if (result instanceof Publisher<?> direct) {
            publisher = (Publisher<Object>) direct;
        } else if (result != null && Publishers.isConvertibleToPublisher(result.getClass())) {
            publisher = Publishers.convertPublisher(conversionService, result, Publisher.class);
        } else {
            return result;
        }
        if (state == null) {
            // not run by the library transport, which alone understands SubscriptionFailure: the publisher passes on as it is
            return publisher;
        }
        Flux<Object> events = Flux.from(publisher);
        if (pendingEvents != null && state.getTransport() == GraphQLTransport.WEBSOCKET) {
            events = pendingEvents.bound(events);
        }
        Executor executor = state.requestExecutor();
        if (executor != null) {
            events = events.publishOn(Schedulers.fromExecutor(executor));
        }
        if (errorHandler != null) {
            // after the hop, so that the exception mappers do not run on the thread that the source signals from
            events = events.onErrorMap(failure -> failure instanceof SubscriptionFailure ? failure : failed(failure, environment));
        }
        return ReactivePropagation.propagate(state.propagatedContext(), events.doOnCancel(state::cancel));
    }

    private Throwable failed(Throwable failure, DataFetchingEnvironment environment) {
        DataFetcherExceptionHandlerParameters parameters = DataFetcherExceptionHandlerParameters.newExceptionParameters()
                .dataFetchingEnvironment(environment)
                .exception(failure)
                .build();
        return new SubscriptionFailure(failure, errorHandler.handleException(parameters).join().getErrors());
    }

    /**
     * The bound of the events that the library holds for one subscription of a WebSocket connection while the client has not
     * read them, and what happens at the bound ({@code micronaut.graphql.tools.graphql-ws.max-pending-events} and
     * {@code overflow-policy}). It is decided once for each field at startup: a subscription field of an application that sets
     * no bound has no such object, and its stream gets no operator and no allocation for it.
     *
     * <p>The bound is {@code onBackpressureBuffer} with the policy's strategy, placed right after the source: it asks the source
     * for all it has and holds the events that the rest of the pipeline did not take, so a source that ignores its demand cannot
     * grow a queue of its own without limit. A source that honours its demand by producing less therefore loses that brake: with
 * {@code error} the bound cancels it, with {@code drop-latest} it goes on producing and the new events are dropped, which the
 * guide documents (keep {@code drop-latest} for hot sources).</p>
     *
     * @param max    the most events held, positive
     * @param policy what happens to the event that finds {@code max} events held
     */
    public record PendingEvents(int max, OverflowPolicy policy) {

        private static final Logger LOG = LoggerFactory.getLogger(PendingEvents.class);

        /**
         * @param configuration the WebSocket options
         * @return the bound, or null when {@code max-pending-events} is {@code 0}
         */
        @Nullable
        public static PendingEvents of(WsConfiguration configuration) {
            return configuration.getMaxPendingEvents() == 0 ? null
                    : new PendingEvents(configuration.getMaxPendingEvents(), configuration.getOverflowPolicy());
        }

        /**
         * @param <T>    the type of the events
         * @param events the events of one subscription, as its source emits them
         * @return the events with the bound applied: past it the stream fails with a {@link SubscriptionFailure} whose error has
         * the code {@code SUBSCRIPTION_OVERFLOW}, or the new event is dropped
         */
        <T> Flux<T> bound(Flux<T> events) {
            AtomicBoolean overflowed = new AtomicBoolean();
            BufferOverflowStrategy strategy = policy == OverflowPolicy.ERROR ? BufferOverflowStrategy.ERROR : BufferOverflowStrategy.DROP_LATEST;
            Flux<T> bounded = events.onBackpressureBuffer(max, dropped -> {
                if (overflowed.compareAndSet(false, true)) {
                    LOG.warn("A subscription of a WebSocket connection has {} events that its client did not read: {}", max,
                            policy == OverflowPolicy.ERROR ? "it is ended" : "the new events are dropped until it reads");
                }
            }, strategy);
            return policy == OverflowPolicy.ERROR
                    ? bounded.onErrorMap(failure -> overflowed.get() && Exceptions.isOverflow(failure) ? overflow() : failure)
                    : bounded;
        }

        private SubscriptionFailure overflow() {
            GraphQLError error = GraphqlErrorBuilder.newError()
                    .message("The subscription was ended because the client did not read its events: more than " + max + " were waiting.")
                    .extensions(Map.of("code", "SUBSCRIPTION_OVERFLOW"))
                    .build();
            return new SubscriptionFailure(new IllegalStateException("pending events over " + max), List.of(error));
        }
    }
}
