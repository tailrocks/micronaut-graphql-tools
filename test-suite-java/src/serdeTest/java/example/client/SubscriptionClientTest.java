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
package example.client;

import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.Property;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.GraphQLSession;
import io.micronaut.graphql.tools.client.GraphQLWebSocketClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionRejectedException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionTimeoutException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubprotocolException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionOverflowException;
import io.micronaut.graphql.tools.client.internal.GraphQLClientConfiguration;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.graphql.tools.client.internal.ws.DefaultGraphQLWebSocketClient;
import io.micronaut.http.client.LoadBalancer;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.TaskScheduler;
import io.micronaut.serde.annotation.Serdeable;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.websocket.WebSocketClient;
import io.micronaut.websocket.WebSocketClientRegistry;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// the JDK HTTP client has no WebSocket support
@DisabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk")
@MicronautTest
@Property(name = "micronaut.graphql.tools.client.subscriptions.max-pending-results", value = "2")
class SubscriptionClientTest {

    // tag::models[]
    @Serdeable
    record Tick(int ticks) {
    }

    @Serdeable
    record Credentials(String token) {
    }
    // end::models[]

    // tag::client[]
    @Inject
    @GraphQLClient(id = "/", webSocketEndpoint = "/subscriptions")
    GraphQLWebSocketClient client;
    // end::client[]

    @Inject
    @GraphQLClient(id = "/", webSocketEndpoint = "/legacy-subscriptions")
    GraphQLWebSocketClient legacy;

    @Inject
    @GraphQLClient(id = "/", webSocketEndpoint = "/subscriptions")
    GraphQLHttpClient http;

    @Inject
    GraphQLClientConfiguration.Subscriptions subscriptions;

    @Inject
    GraphQLCodec codec;

    @Inject
    WebSocketClientRegistry<?> webSocketClients;

    @Inject
    BeanContext beanContext;

    @Inject
    @Named(TaskExecutors.SCHEDULED)
    TaskScheduler scheduler;

    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final String COMPLETE = "{\"id\":\"1\",\"type\":\"complete\"}";

    private static GraphQLRequest<Tick> ticks(boolean hang, String label) {
        return ticks(hang, label, 3);
    }

    private static GraphQLRequest<Tick> ticks(boolean hang, String label, int count) {
        return GraphQLRequest.builder(Tick.class)
                .document("subscription Ticks($hang: Boolean, $label: String, $count: Int) { ticks }")
                .operationName("Ticks")
                .variable("hang", hang)
                .variable("label", label)
                .variable("count", count)
                .build();
    }

    private static GraphQLRequest<Tick> ticks(boolean hang) {
        return ticks(hang, UUID.randomUUID().toString());
    }

    @Test
    void anAuthenticatedSubscriptionStreamsTheResults() {
        // tag::authenticated[]
        String label = UUID.randomUUID().toString();
        List<GraphQLResponse<Tick>> results = Flux.from(client.subscribe(ticks(false, label), new Credentials("secret")))
                .collectList().block(WAIT);

        assertEquals(List.of(new Tick(1), new Tick(2), new Tick(3)), results.stream().map(GraphQLResponse::data).toList());
        // end::authenticated[]
        assertEquals("{\"type\":\"connection_init\",\"payload\":{\"token\":\"secret\"}}", SubscriptionServer.connection(label).received.get(0));
    }

    @Test
    void aSubscriptionOfASessionCarriesTheHeadersAndTheCookiesOfTheSession() {
        // tag::session-subscription[]
        GraphQLSession session = http.newSession(Map.of("X-Tenant", "books"));
        session.setHeader("Authorization", "Bearer login-token");
        session.addCookie(GraphQLSession.Cookie.of("sid", "abc"));

        // the handshake of each subscription carries the headers and the cookies that match its path
        GraphQLWebSocketClient socket = session.webSocket();
        String label = UUID.randomUUID().toString();
        List<GraphQLResponse<Tick>> results = Flux.from(socket.subscribe(ticks(false, label), new Credentials("secret")))
                .collectList().block(WAIT);
        // end::session-subscription[]

        assertEquals(3, results.size());
        Map<String, String> handshake = SubscriptionServer.connection(label).headers;
        assertEquals("books", handshake.get("x-tenant"));
        assertEquals("Bearer login-token", handshake.get("authorization"));
        assertEquals("sid=abc", handshake.get("cookie"));

        session.setHeader("X-Tenant", "films");
        String next = UUID.randomUUID().toString();
        Flux.from(socket.subscribe(ticks(false, next), new Credentials("secret"))).collectList().block(WAIT);
        assertEquals("films", SubscriptionServer.connection(next).headers.get("x-tenant"));
        assertEquals("books", SubscriptionServer.connection(label).headers.get("x-tenant"));
    }

    @Test
    void aMapIsAConnectionPayloadToo() {
        List<GraphQLResponse<Tick>> results = Flux.from(client.subscribe(ticks(false), Map.of("token", "secret"))).collectList().block(WAIT);

        assertEquals(3, results.size());
    }

    @Test
    void aRejectionIsItsOwnException() {
        // tag::rejected[]
        GraphQLConnectionRejectedException rejected = assertThrows(GraphQLConnectionRejectedException.class,
                () -> Flux.from(client.subscribe(ticks(false), new Credentials("wrong"))).blockLast(WAIT));

        assertEquals(4403, rejected.getCloseCode());
        // end::rejected[]
        assertEquals("connection-rejected", rejected.getCode());
    }

    @Test
    void aMissingAcknowledgementIsItsOwnException() {
        // tag::ack-timeout[]
        GraphQLConnectionTimeoutException timeout = assertThrows(GraphQLConnectionTimeoutException.class,
                () -> Flux.from(client.subscribe(ticks(false), new Credentials("silent"))).blockLast(WAIT));

        assertEquals(Duration.ofSeconds(3), timeout.getTimeout());
        // end::ack-timeout[]
        assertEquals("connection-ack-timeout", timeout.getCode());
    }

    @Test
    void aServerThatNeverAnswersTheUpgradeTimesOutTheHandshake() throws Exception {
        try (ServerSocket silent = new ServerSocket(0)) {
            AtomicReference<Socket> accepted = new AtomicReference<>();
            Thread acceptor = new Thread(() -> {
                try {
                    accepted.set(silent.accept());
                } catch (IOException closedByTheTest) {
                    // the socket is closed by the test
                }
            }, "silent-upgrade-server");
            acceptor.setDaemon(true);
            acceptor.start();
            WebSocketClient transport = webSocketClients.resolveWebSocketClient(null,
                    LoadBalancer.fixed(URI.create("ws://localhost:" + silent.getLocalPort())), null, beanContext);
            try {
                GraphQLWebSocketClient handshaking = new DefaultGraphQLWebSocketClient(transport, codec, scheduler,
                        subscriptions.getConnectionAckTimeout(), null, 2, "/graphql-ws");

                GraphQLConnectionTimeoutException timeout = assertThrows(GraphQLConnectionTimeoutException.class,
                        () -> Flux.from(handshaking.subscribe(ticks(false))).blockLast(WAIT));

                assertEquals(subscriptions.getConnectionAckTimeout(), timeout.getTimeout());
                assertEquals("connection-ack-timeout", timeout.getCode());
                acceptor.join(WAIT.toMillis());
                assertNotNull(accepted.get(), "the server socket accepted the TCP connection");
            } finally {
                transport.close();
                Socket socket = accepted.get();
                if (socket != null) {
                    socket.close();
                }
            }
        }
    }

    @Test
    void aTransportCloseCodeIsReportedWithTheCode() {
        // tag::close-code[]
        GraphQLSubscriptionException closed = assertThrows(GraphQLSubscriptionException.class,
                () -> Flux.from(client.subscribe(ticks(false), new Credentials("expired"))).blockLast(WAIT));

        assertEquals(4401, closed.getCloseCode());
        // end::close-code[]
        assertEquals("subscription-closed", closed.getCode());
    }

    @Test
    void cancellingSendsCompleteAndClosesWithNormalClosure() throws Exception {
        // tag::cancel[]
        String label = UUID.randomUUID().toString();
        List<GraphQLResponse<Tick>> first = Flux.from(client.subscribe(ticks(true, label, 1), new Credentials("secret")))
                .take(1).collectList().block(WAIT);

        assertEquals(List.of(new Tick(1)), first.stream().map(GraphQLResponse::data).toList());
        // end::cancel[]
        SubscriptionServer.Connection connection = SubscriptionServer.connection(label);
        assertEquals(1000, connection.closed.get(WAIT.toSeconds(), TimeUnit.SECONDS));
        assertEquals(COMPLETE, connection.received.get(connection.received.size() - 1));
    }

    @Test
    void anAuthenticatedSubscriptionFailsWhenItsConfiguredPendingResultLimitIsExceeded() throws Exception {
        String label = UUID.randomUUID().toString();
        CountDownLatch terminal = new CountDownLatch(1);
        AtomicInteger results = new AtomicInteger();
        AtomicBoolean completed = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<Subscription> demand = new AtomicReference<>();

        client.subscribe(ticks(true, label), new Credentials("secret")).subscribe(new Subscriber<>() {
            @Override
            public void onSubscribe(Subscription subscription) {
                // Keep demand at zero so the server's three results exceed the configured limit of two.
                demand.set(subscription);
            }

            @Override
            public void onNext(GraphQLResponse<Tick> result) {
                results.incrementAndGet();
            }

            @Override
            public void onError(Throwable throwable) {
                failure.set(throwable);
                terminal.countDown();
            }

            @Override
            public void onComplete() {
                completed.set(true);
                terminal.countDown();
            }
        });

        boolean terminated = terminal.await(WAIT.toSeconds(), TimeUnit.SECONDS);
        if (!terminated) {
            demand.get().cancel();
        }
        assertTrue(terminated);
        assertTrue(failure.get() instanceof GraphQLSubscriptionOverflowException);
        GraphQLSubscriptionOverflowException overflow = (GraphQLSubscriptionOverflowException) failure.get();
        assertEquals("subscription-overflow", overflow.getCode());
        assertEquals(1008, overflow.getCloseCode());
        assertEquals(0, results.get());
        assertFalse(completed.get());
        assertEquals(1008, SubscriptionServer.connection(label).closed.get(WAIT.toSeconds(), TimeUnit.SECONDS));
    }

    @Test
    void aServerThatSpeaksAnotherSubprotocolIsNamed() {
        // tag::subprotocol[]
        GraphQLSubprotocolException mismatch = assertThrows(GraphQLSubprotocolException.class,
                () -> Flux.from(legacy.subscribe(ticks(false))).blockLast(WAIT));

        assertEquals("graphql-transport-ws", mismatch.getOffered());
        assertEquals("", mismatch.getNegotiated());
        // end::subprotocol[]
        assertTrue(mismatch.getMessage().contains("graphql-transport-ws"));
    }
}
