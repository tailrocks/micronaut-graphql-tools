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
package io.micronaut.graphql.tools.client.internal;

import io.micronaut.aop.InterceptedMethod;
import io.micronaut.aop.InterceptorBean;
import io.micronaut.aop.MethodInterceptor;
import io.micronaut.aop.MethodInvocationContext;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.async.publisher.Publishers;
import io.micronaut.core.convert.ConversionService;
import io.micronaut.core.order.Ordered;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.internal.observer.ClientRequestObserver;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.graphql.tools.client.internal.ws.SubscriptionTransports;
import io.micronaut.http.client.HttpClientRegistry;
import io.micronaut.inject.ExecutableMethod;
import jakarta.inject.Singleton;
import org.reactivestreams.Publisher;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The introduction advice of the declarative client. It turns a call of a method that carries {@code @GraphQLOperation} into a
 * request, sends it with the Micronaut HTTP client and returns the response as the declared type. Any other method of the
 * interface goes on to the Micronaut HTTP client advice.
 *
 * <p>Each method of each client gets one {@link OperationPlan} on its first call, from the metadata that the annotation
 * processor wrote and the signature of the method, both known at compile time. The plan is cached, and a call parses no GraphQL
 * and reads no annotation. The plan belongs to the client type as well as to the method: an interface that extends a client
 * inherits its methods, and an inherited method is equal to the one of the parent, while the client has its own service, headers
 * and compiled operations.</p>
 */
@Internal
@Singleton
@InterceptorBean(GraphQLClient.class)
public final class GraphQLClientIntroductionAdvice implements MethodInterceptor<Object, Object> {

    private final HttpClientRegistry<?> registry;
    private final ServiceEndpoints endpoints;
    private final GraphQLCodec codec;
    private final ConversionService conversionService;
    private final ClientRequestObserver[] observers;
    @Nullable
    private final SubscriptionTransports transports;
    private final ConcurrentHashMap<Class<?>, ConcurrentHashMap<ExecutableMethod<?, ?>, OperationPlan>> plans = new ConcurrentHashMap<>();

    GraphQLClientIntroductionAdvice(HttpClientRegistry<?> registry, ServiceEndpoints endpoints, GraphQLCodec codec,
                                    ConversionService conversionService, List<ClientRequestObserver> observers,
                                    @Nullable SubscriptionTransports transports) {
        this.transports = transports;
        this.registry = registry;
        this.endpoints = endpoints;
        this.codec = codec;
        this.conversionService = conversionService;
        this.observers = DefaultGraphQLHttpClient.snapshotObservers(observers);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }

    @Override
    public Object intercept(MethodInvocationContext<Object, Object> context) {
        OperationPlan plan = plan(context);
        if (plan == OperationPlan.NOT_AN_OPERATION) {
            return context.proceed();
        }
        Object[] values = context.getParameterValues();
        return switch (plan.shape()) {
            case SYNC -> plan.blocking(values);
            case FUTURE -> plan.send(values);
            case PUBLISHER -> {
                Publisher<?> publisher = Publishers.fromCompletableFuture(() -> plan.send(values));
                yield InterceptedMethod.of(context, conversionService).handleResult(publisher);
            }
            case SUBSCRIPTION -> {
                // the stream of the subscription is a bare Publisher, so a Flux or a Flow is built from it
                Publisher<?> stream = plan.subscribe(values);
                Class<?> returned = context.getReturnType().getType();
                yield returned.isInstance(stream) ? stream : conversionService.convert(stream, returned)
                        .orElseThrow(() -> new GraphQLClientException(GraphQLClientException.UNSUPPORTED_SIGNATURE,
                                context.getExecutableMethod().getDeclaringType().getName() + "#" + context.getMethodName()
                                        + ": no converter builds " + returned.getName() + " from a Publisher; add io.micronaut.reactor:micronaut-reactor "
                                        + "for Flux, or the Micronaut Kotlin runtime for Flow, or return a Publisher"));
            }
            case SUSPEND -> InterceptedMethod.of(context, conversionService).handleResult(plan.send(values));
            case SUSPEND_RETRY -> {
                // Register an incomplete stage so an inline failure cannot escape the scheduled retry as a throw.
                CompletableFuture<Object> bridge = new CompletableFuture<>();
                Object suspended = InterceptedMethod.of(context, conversionService).handleResult(bridge);
                try {
                    plan.send(values).whenComplete((value, failure) -> {
                        if (failure == null) {
                            bridge.complete(value);
                        } else {
                            bridge.completeExceptionally(failure);
                        }
                    });
                } catch (Throwable failure) {
                    bridge.completeExceptionally(failure);
                }
                yield suspended;
            }
        };
    }

    private OperationPlan plan(MethodInvocationContext<Object, Object> context) {
        ExecutableMethod<Object, Object> method = context.getExecutableMethod();
        // the class that implements the client interface, one for each client
        Class<?> client = context.getTarget().getClass();
        ConcurrentHashMap<ExecutableMethod<?, ?>, OperationPlan> methods = plans.get(client);
        if (methods == null) {
            methods = plans.computeIfAbsent(client, type -> new ConcurrentHashMap<>());
        }
        OperationPlan plan = methods.get(method);
        if (plan == null) {
            plan = OperationPlan.of(context, registry, endpoints, codec, conversionService, observers, transports);
            OperationPlan existing = methods.putIfAbsent(method, plan);
            if (existing != null) {
                plan = existing;
            }
        }
        return plan;
    }
}
