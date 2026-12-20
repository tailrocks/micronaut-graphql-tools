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

import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Prototype;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.http.client.HttpClient;
import io.micronaut.inject.InjectionPoint;
import io.micronaut.serde.ObjectMapper;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Creates the {@link GraphQLHttpClient} of an injection point of {@link GraphQLClient}, through the {@link ClientAssembler} that the
 * registry of clients uses too. An injection point that has no {@code @GraphQLClient}, such as a {@code Provider} or a
 * {@code BeanProvider}, fails with a message that names the other ways to get a client.
 */
@Internal
@Factory
final class GraphQLHttpClientFactory {

    static final String NO_TARGET = "A GraphQLHttpClient needs a target: inject it with @GraphQLClient(\"<service id>\"), for example "
            + "@Inject @GraphQLClient(\"books\") GraphQLHttpClient client; or with @Named(\"<name>\") for a client that "
            + GraphQLClientConfiguration.PREFIX + ".clients.<name> configures; or call GraphQLHttpClients.forService(\"<service id or URL>\") "
            + "when the target is known at run time, also behind a Provider or a BeanProvider";

    @Prototype
    GraphQLHttpClient graphQLHttpClient(@Nullable InjectionPoint<?> injectionPoint, ClientAssembler assembler, List<GraphQLClientObserver> observers) {
        AnnotationMetadata metadata = injectionPoint == null ? AnnotationMetadata.EMPTY_METADATA : injectionPoint.getAnnotationMetadata();
        if (!metadata.hasAnnotation(GraphQLClient.class)) {
            throw new ConfigurationException(NO_TARGET);
        }
        return assembler.forInjectionPoint(metadata, observers);
    }

    static DefaultGraphQLHttpClient create(HttpClient transport, GraphQLCodec codec, String endpoint, String path,
                                           CookieJar.Limits cookieLimits, GraphQLClientObserver[] observers,
                                           @Nullable Consumer<MutableHttpRequest<?>> clientWideRequest,
                                           Map<String, String> sessionHeaders, Clock sessionClock, boolean failOnErrorStatus,
                                           @Nullable SessionWebSockets webSockets) {
        return new DefaultGraphQLHttpClient(transport, codec, endpoint, path, cookieLimits, observers, clientWideRequest, sessionHeaders,
                sessionClock, failOnErrorStatus, webSockets);
    }

    static GraphQLHttpClient.Managed createManaged(HttpClient transport, GraphQLCodec codec, String endpoint, String path,
                                                   CookieJar.Limits cookieLimits, GraphQLClientObserver[] observers,
                                                   @Nullable Consumer<MutableHttpRequest<?>> clientWideRequest,
                                                   Map<String, String> sessionHeaders, Clock sessionClock, boolean failOnErrorStatus,
                                                   @Nullable HttpClient ownedTransport,
                                                   @Nullable ObjectMapper.CloseableObjectMapper ownedMapper) {
        return new ManagedGraphQLHttpClient(transport, codec, endpoint, path, cookieLimits, observers, clientWideRequest, sessionHeaders,
                sessionClock, failOnErrorStatus, null, ownedTransport, ownedMapper);
    }
}
