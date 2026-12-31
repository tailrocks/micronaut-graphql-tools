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
package io.micronaut.graphql.tools.tck;

import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.ApplicationContextBuilder;
import io.micronaut.core.type.Argument;
import io.micronaut.json.JsonMapper;
import io.micronaut.runtime.server.EmbeddedServer;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The end-to-end checks of the {@code graphql-transport-ws} support (#29), run by each example suite against its own
 * fixtures of the scenario {@code websocket}: a real client, over a real socket, speaks the protocol to the running
 * application. Each check starts the application of its own, so that no state (a counter, a connection) leaks between
 * checks. A failed expectation is an {@link AssertionError} that names it.
 */
public final class WebSocketTck {

    /** The token that the connection interceptor of the scenario accepts, with the attribute {@code user=alice}. */
    private static final String TOKEN = "secret";
    /** The message of the exceptions that no mapper handles in the scenario: it must never reach a client. */
    private static final String SECRET = "secret internal detail";
    private static final String SUBPROTOCOL = "graphql-transport-ws";
    private static final String APOLLO_SUBPROTOCOL = "graphql-ws";
    private static final String APOLLO_PATH = "/apollo-ws";
    private static final String TWO_FRAGMENTS = "fragment A on Query { __typename } fragment B on Query { __typename }";
    private static final long SECONDS = 10;

    private static final List<String> CHECKS = List.of(
            "subscribe-and-receive",
            "subscription-return-types",
            "direct-subscription-api-result",
            "same-operation-id-after-reconnect",
            "operation-ids-are-per-connection",
            "rejecting-interceptor-closes",
            "accepting-interceptor-attributes",
            "transport-per-entry",
            "null-only-data-keeps-payload",
            "empty-values-like-http",
            "apollo-empty-values-like-http",
            "empty-values-under-non-default-inclusion",
            "events-off-event-loop-with-context",
            "blocking-resolver-off-event-loop",
            "operations-of-one-connection-share-the-upgrade-request",
            "complete-cancels",
            "close-cancels",
            "abort-cancels",
            "finished-operation-frees-id",
            "finished-operation-is-not-cancelled",
            "subscribe-with-variables-and-operation-name",
            "configured-path",
            "init-timeout-configured",
            "concurrent-subscriptions-are-isolated",
            "protocol-errors",
            "publisher-error-unmapped",
            "publisher-error-mapped",
            "event-errors-customized",
            "unwritable-values",
            "subscription-loader-caching-off",
            "fragments-counted-where-they-stand",
            "apollo-init-payload-reaches-interceptor",
            "apollo-rejecting-interceptor-closes",
            "apollo-start-before-acknowledgement",
            "apollo-start-without-init-refused",
            "apollo-second-init-closes",
            "apollo-init-timeout-configured",
            "fragment-definitions-over-limit",
            "apollo-fragment-definitions-over-limit",
            "document-tokens-over-limit",
            "apollo-document-tokens-over-limit",
            "apollo-wire-format",
            "apollo-wire-format-stop",
            "apollo-wire-format-unparseable",
            "apollo-mutation-refused",
            "apollo-keep-alive-beside-a-client-that-does-not-read",
            "foreign-origin-refused",
            "apollo-foreign-origin-refused",
            "operations-over-limit",
            "apollo-operations-over-limit",
            "stopped-operation-counts",
            "unread-answers-close");

    private static final String CONFIGURED_PATH = "/configured-ws";

    /** A header with an empty value, which {@code requestHeader} answers: the upgrade request and the HTTP request send it. */
    private static final Map<String, String> EMPTY_HEADER = Map.of("X-Tck", "");

    /** Operations whose results hold empty lists, strings and objects, and the answer to each; every result has empty extensions. */
    private static final Map<String, String> EMPTY_VALUE_ANSWERS = emptyValueAnswers();

    private static Map<String, String> emptyValueAnswers() {
        Map<String, String> answers = new LinkedHashMap<>();
        answers.put("{ cancelledOperations }", "{\"data\":{\"cancelledOperations\":[]},\"extensions\":{}}");
        answers.put("{ requestHeader }", "{\"data\":{\"requestHeader\":\"\"},\"extensions\":{}}");
        answers.put("{ nothing @skip(if: true) }", "{\"data\":{},\"extensions\":{}}");
        answers.put("{ __schema { queryType { name @skip(if: true) } } }", "{\"data\":{\"__schema\":{\"queryType\":{}}},\"extensions\":{}}");
        answers.put("{ nothing cancelledOperations requestHeader __type(name: \"Query\") { interfaces { name } enumValues { name } } }",
                "{\"data\":{\"nothing\":null,\"cancelledOperations\":[],\"requestHeader\":\"\",\"__type\":{\"interfaces\":[],\"enumValues\":null}},"
                        + "\"extensions\":{}}");
        return answers;
    }

    private WebSocketTck() {
    }

    private static Map<String, Object> properties(String check) {
        Map<String, Object> properties = Tck.applicationProperties("websocket");
        if ("unwritable-values".equals(check) || check.startsWith("empty-values-under-non-default")) {
            properties.put("graphql.graphql-apollo-ws.enabled", true);
            properties.put("graphql.graphql-apollo-ws.path", APOLLO_PATH);
            properties.put("graphql.graphql-apollo-ws.keep-alive-enabled", false);
        }
        if (check.startsWith("empty-values-under-non-default")) {
            properties.put("jackson.serialization-inclusion", "NON_DEFAULT");
        }
        if ("stopped-operation-counts".equals(check)) {
            properties.put("micronaut.graphql.tools.graphql-ws.max-operations", 1);
        }
        if (check.endsWith("operations-over-limit")) {
            properties.put("micronaut.graphql.tools.graphql-ws.max-operations", 2);
        }
        if ("unread-answers-close".equals(check)) {
            properties.put("micronaut.graphql.tools.graphql-ws.max-unsent-characters", 10_000);
            properties.put("micronaut.graphql.tools.graphql-ws.unsent-timeout", "2s");
            properties.put("graphql.graphql-apollo-ws.enabled", true);
            properties.put("graphql.graphql-apollo-ws.path", APOLLO_PATH);
            properties.put("graphql.graphql-apollo-ws.keep-alive-enabled", false);
        }
        if (check.endsWith("document-tokens-over-limit")) {
            properties.put("micronaut.graphql.tools.protection.max-tokens", 5);
        }
        if (check.endsWith("fragment-definitions-over-limit")) {
            properties.put("micronaut.graphql.tools.protection.max-fragments", 1);
        }
        if ("fragments-counted-where-they-stand".equals(check)) {
            properties.put("micronaut.graphql.tools.protection.max-complexity", 3);
            properties.put("micronaut.graphql.tools.protection.count-fragments", "expanded");
        } else if ("configured-path".equals(check)) {
            properties.put("graphql.graphql-ws.path", CONFIGURED_PATH);
        } else if ("init-timeout-configured".equals(check)) {
            properties.put("graphql.graphql-ws.connection-init-wait-timeout", "1s");
        } else if (check.startsWith("apollo-")) {
            properties.put("graphql.graphql-apollo-ws.enabled", true);
            properties.put("graphql.graphql-apollo-ws.path", APOLLO_PATH);
            properties.put("graphql.graphql-apollo-ws.keep-alive-enabled", false);
            if ("apollo-init-timeout-configured".equals(check)) {
                properties.put("graphql.graphql-ws.connection-init-wait-timeout", "1s");
            }
        }
        if ("apollo-keep-alive-beside-a-client-that-does-not-read".equals(check)) {
            properties.put("graphql.graphql-apollo-ws.keep-alive-enabled", true);
            properties.put("graphql.graphql-apollo-ws.keep-alive-interval", "200ms");
        }
        if (check.endsWith("foreign-origin-refused")) {
            properties.put("tck.websocket.origin-check", true);
        }
        if (check.endsWith("foreign-origin-refused") || "cors-origin-check".equals(check)) {
            // the server of a check is on a loopback address, where Micronaut may refuse another origin by itself
            properties.put("micronaut.server.cors.localhost-pass-through", true);
            properties.put("micronaut.server.cors.loopback-host-check", false);
        }
        return properties;
    }

    /**
     * @return the names of the checks
     */
    public static List<String> checks() {
        return CHECKS;
    }

    /**
     * Runs one check against a fresh application.
     *
     * @param check one of {@link #checks()}
     */
    public static void run(String check) {
        if (!CHECKS.contains(check)) {
            throw new IllegalArgumentException("No such check: " + check);
        }
        ApplicationContextBuilder application = ApplicationContext.builder().properties(properties(check));
        if (check.contains("empty-values")) {
            application.singletons(new EmptyExtensions());
        }
        try (ApplicationContext context = application.start();
             HttpClient client = HttpClient.newHttpClient()) {
            EmbeddedServer server = context.getBean(EmbeddedServer.class).start();
            Env env = new Env(client, context.getBean(JsonMapper.class), server.getHost() + ":" + server.getPort(),
                    "configured-path".equals(check) ? CONFIGURED_PATH : "/graphql-ws");
            switch (check) {
                case "subscribe-and-receive" -> subscribeAndReceive(env);
                case "subscription-return-types" -> subscriptionReturnTypes(env);
                case "direct-subscription-api-result" -> directSubscriptionApiResult(context);
                case "same-operation-id-after-reconnect" -> sameOperationIdAfterReconnect(env);
                case "operation-ids-are-per-connection" -> operationIdsArePerConnection(env);
                case "rejecting-interceptor-closes" -> rejectingInterceptorCloses(env);
                case "accepting-interceptor-attributes" -> acceptingInterceptorAttributes(env);
                case "transport-per-entry" -> transportPerEntry(env);
                case "null-only-data-keeps-payload" -> nullOnlyDataKeepsPayload(env);
                case "empty-values-like-http" -> emptyValuesLikeHttp(env);
                case "apollo-empty-values-like-http" -> apolloEmptyValuesLikeHttp(env);
                case "empty-values-under-non-default-inclusion" -> {
                    emptyValuesLikeHttp(env);
                    apolloEmptyValuesLikeHttp(env);
                }
                case "events-off-event-loop-with-context" -> eventsOffEventLoopWithContext(env);
                case "operations-of-one-connection-share-the-upgrade-request" -> operationsShareUpgradeRequest(env);
                case "blocking-resolver-off-event-loop" -> blockingResolverOffEventLoop(env);
                case "complete-cancels" -> completeCancels(env);
                case "close-cancels" -> closeCancels(env);
                case "abort-cancels" -> abortCancels(env);
                case "finished-operation-frees-id" -> finishedOperationFreesId(env);
                case "finished-operation-is-not-cancelled" -> finishedOperationIsNotCancelled(env);
                case "subscribe-with-variables-and-operation-name" -> subscribeWithVariablesAndOperationName(env);
                case "configured-path" -> configuredPath(env);
                case "init-timeout-configured" -> initTimeoutConfigured(env);
                case "concurrent-subscriptions-are-isolated" -> concurrentSubscriptionsAreIsolated(env);
                case "subscription-loader-caching-off" -> subscriptionLoaderCachingOff(env);
                case "fragments-counted-where-they-stand" -> fragmentsCountedWhereTheyStand(env);
                case "publisher-error-unmapped" -> publisherErrorUnmapped(env);
                case "publisher-error-mapped" -> publisherErrorMapped(env);
                case "event-errors-customized" -> eventErrorsCustomized(env);
                case "unwritable-values" -> unwritableValues(env);
                case "apollo-init-payload-reaches-interceptor" -> apolloInitPayloadReachesInterceptor(env);
                case "apollo-rejecting-interceptor-closes" -> apolloRejectingInterceptorCloses(env);
                case "apollo-start-before-acknowledgement" -> apolloStartBeforeAcknowledgement(env);
                case "apollo-start-without-init-refused" -> apolloStartWithoutInitRefused(env);
                case "apollo-second-init-closes" -> apolloSecondInitCloses(env);
                case "apollo-init-timeout-configured" -> apolloInitTimeoutConfigured(env);
                case "fragment-definitions-over-limit" -> fragmentDefinitionsOverLimit(env);
                case "apollo-fragment-definitions-over-limit" -> apolloFragmentDefinitionsOverLimit(env);
                case "operations-over-limit" -> operationsOverLimit(env);
                case "apollo-operations-over-limit" -> apolloOperationsOverLimit(env);
                case "stopped-operation-counts" -> stoppedOperationCounts(env);
                case "unread-answers-close" -> unreadAnswersClose(env);
                case "document-tokens-over-limit" -> documentTokensOverLimit(env);
                case "apollo-document-tokens-over-limit" -> apolloDocumentTokensOverLimit(env);
                case "apollo-wire-format" -> apolloWireFormat(env);
                case "apollo-wire-format-stop" -> apolloWireFormatStop(env);
                case "apollo-wire-format-unparseable" -> apolloWireFormatUnparseable(env);
                case "apollo-mutation-refused" -> apolloMutationRefused(env);
                case "apollo-keep-alive-beside-a-client-that-does-not-read" -> apolloKeepAliveBesideStalledClient(env);
                case "foreign-origin-refused" -> foreignOriginRefused(env, SUBPROTOCOL, env.path());
                case "apollo-foreign-origin-refused" -> foreignOriginRefused(env, APOLLO_SUBPROTOCOL, APOLLO_PATH);
                default -> protocolErrors(env);
            }
        } catch (AssertionError | RuntimeException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(check + ": interrupted", e);
        } catch (Exception e) {
            throw new AssertionError(check + ": " + e, e);
        }
    }

    // A client that sends connection_init with the token and subscribes receives the events and the completion.
    private static void subscribeAndReceive(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "subscription { ticks(count: 3) { number } }");
            for (int i = 0; i < 3; i++) {
                Map<String, Object> next = socket.next();
                expect("next", next.get("type"), next);
                expect("1", next.get("id"), next);
                expect(i, path(next, "payload", "data", "ticks", "number"), next);
            }
            Map<String, Object> complete = socket.next();
            expect("complete", complete.get("type"), complete);
            expect("1", complete.get("id"), complete);

            socket.subscribe("2", "{ status(id: \"query\") }");
            Map<String, Object> query = socket.next();
            expect("next", query.get("type"), query);
            expect("2", query.get("id"), query);
            expect(false, path(query, "payload", "errors") != null, query);
            expect("query query", path(query, "payload", "data", "status"), query);
            complete = socket.next();
            expect("complete", complete.get("type"), complete);
            expect("2", complete.get("id"), complete);

            socket.subscribe("3", "mutation { status(id: \"mutation\") }");
            Map<String, Object> mutation = socket.next();
            expect("next", mutation.get("type"), mutation);
            expect("3", mutation.get("id"), mutation);
            expect(false, path(mutation, "payload", "errors") != null, mutation);
            expect("mutation mutation", path(mutation, "payload", "data", "status"), mutation);
            complete = socket.next();
            expect("complete", complete.get("type"), complete);
            expect("3", complete.get("id"), complete);

            socket.subscribe("4", "subscription { status(id: \"subscription\") }");
            Map<String, Object> subscription = socket.next();
            expect("next", subscription.get("type"), subscription);
            expect("4", subscription.get("id"), subscription);
            expect(false, path(subscription, "payload", "errors") != null, subscription);
            expect("subscription subscription", path(subscription, "payload", "data", "status"), subscription);
            complete = socket.next();
            expect("complete", complete.get("type"), complete);
            expect("4", complete.get("id"), complete);
        }
    }

    // The in-process GraphQL API returns the subscription event publisher in ExecutionResult.data; the transport then
    // consumes it and sends each event as a separate response payload.
    private static void directSubscriptionApiResult(ApplicationContext context) {
        GraphQL graphQL = context.getBean(GraphQL.class);
        ExecutionResult query = graphQL.execute("{ number }");
        expect(List.of(), query.getErrors(), query);
        Object queryData = query.getData();
        expect(true, queryData instanceof Map<?, ?>, query);
        if (queryData instanceof Map<?, ?> fields) {
            expect(1, fields.get("number"), query);
        }

        directSubscriptionEvent(graphQL, "subscription { number }", "number", 2);
        directSubscriptionEvent(graphQL, "subscription { status(id: \"direct\") }", "status", "subscription direct");
    }

    private static void directSubscriptionEvent(GraphQL graphQL, String operation, String field, Object expectedValue) {
        ExecutionResult result = graphQL.execute(operation);
        expect(List.of(), result.getErrors(), result);
        Object subscriptionData = result.getData();
        expect(true, subscriptionData instanceof Publisher<?>, result);
        if (!(subscriptionData instanceof Publisher<?> publisher)) {
            return;
        }

        List<ExecutionResult> events = Flux.from(publisher)
                .map(ExecutionResult.class::cast)
                .collectList()
                .block(Duration.ofSeconds(SECONDS));
        expect(true, events != null, result);
        if (events == null) {
            return;
        }
        expect(1, events.size(), events);
        if (events.size() != 1) {
            return;
        }

        ExecutionResult event = events.get(0);
        expect(List.of(), event.getErrors(), event);
        Object eventData = event.getData();
        expect(true, eventData instanceof Map<?, ?>, event);
        if (eventData instanceof Map<?, ?> fields) {
            expect(expectedValue, fields.get(field), event);
        }
    }

    // With a complexity limit of 3 and fragments counted at each spread, a fragment that is used twice counts twice, over a
    // subscription and over a query alike.
    private static void fragmentsCountedWhereTheyStand(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            expectSubscriptionEvents(socket, "within", "subscription { ticks(count: 1) { ...N again: number } } fragment N on Tick { number }",
                    List.of(Map.of("ticks", Map.of("number", 0, "again", 0))));
            expectRejected(socket, "subscription", "subscription { ticks(count: 1) { ...N again: eventLabel ...N } } fragment N on Tick { number }",
                    "maximum query complexity exceeded 4 > 3");
            expectRejected(socket, "query", "{ a: status(id: \"a\") ...Q ...Q ...Q } fragment Q on Query { number }",
                    "maximum query complexity exceeded 4 > 3");
        }
    }

    private static void expectRejected(Socket socket, String id, String query, String message) throws Exception {
        socket.subscribe(id, query);
        Map<String, Object> answer = socket.next();
        expect(id, answer.get("id"), answer);
        expect(true, String.valueOf(answer).contains(message), answer);
        // a "next" message with the error is followed by the completion; an "error" message ends the operation
        if ("next".equals(answer.get("type"))) {
            Map<String, Object> complete = socket.next();
            expect("complete", complete.get("type"), complete);
        }
    }

    private static void subscriptionReturnTypes(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            expectSubscriptionEvents(socket, "numbers", "subscription { tickNumbers }", List.of(
                    Map.of("tickNumbers", 1), Map.of("tickNumbers", 2), Map.of("tickNumbers", 3)));
            expectSubscriptionEvents(socket, "objects", "subscription { ticks(count: 2) { number eventLabel } }", List.of(
                    Map.of("ticks", Map.of("number", 0, "eventLabel", "0@null")),
                    Map.of("ticks", Map.of("number", 1, "eventLabel", "1@null"))));
            expectSubscriptionEvents(socket, "async", "subscription { asyncNames }", List.of(
                    Map.of("asyncNames", "x"), Map.of("asyncNames", "y")));
            expectSubscriptionEvents(socket, "wrapped", "subscription { wrappedTick { number eventLabel } }", List.of(
                    Map.of("wrappedTick", Map.of("number", 4, "eventLabel", "4@event-4"))));
        }
    }

    private static void expectSubscriptionEvents(Socket socket, String id, String query, List<Map<String, ?>> expectedData) throws Exception {
        socket.subscribe(id, query);
        for (Map<String, ?> data : expectedData) {
            Map<String, Object> next = socket.next();
            expect("next", next.get("type"), next);
            expect(id, next.get("id"), next);
            expect(Map.of("data", data), next.get("payload"), query);
        }
        Map<String, Object> complete = socket.next();
        expect("complete", complete.get("type"), complete);
        expect(id, complete.get("id"), complete);
    }

    // The upstream handler kept the operations of all sessions in one map and never removed them on close, so a client
    // that reconnected and used the same id was closed with 4409.
    private static void sameOperationIdAfterReconnect(Env env) throws Exception {
        try (Socket first = env.connect(Map.of())) {
            first.init(TOKEN);
            first.subscribe("1", "subscription { endless { number } }");
            expect("next", first.next().get("type"), "the first event");
        }
        try (Socket second = env.connect(Map.of())) {
            second.init(TOKEN);
            second.subscribe("1", "subscription { ticks(count: 2) { number } }");
            expect("next", second.next().get("type"), "first event of the second connection");
            expect("next", second.next().get("type"), "second event of the second connection");
            expect("complete", second.next().get("type"), "completion of the second connection");
        }
    }

    // An empty value is not a missing value: each message carries the result as the HTTP answer of the same operation does.
    private static void emptyValuesLikeHttp(Env env) throws Exception {
        try (Socket socket = env.connect(EMPTY_HEADER)) {
            socket.init(TOKEN);
            for (Map.Entry<String, String> operation : EMPTY_VALUE_ANSWERS.entrySet()) {
                Map<String, Object> answer = env.json().readValue(operation.getValue(), OBJECT);
                expect(answer, env.post(operation.getKey(), EMPTY_HEADER), "over HTTP: " + operation.getKey());
                socket.subscribe("1", operation.getKey());
                Map<String, Object> next = socket.next();
                expect(answer, next.get("payload"), operation.getKey());
                expect("complete", socket.next().get("type"), operation.getKey());
            }
            socket.subscribe("2", "subscription { ticks(count: 1) { number @skip(if: true) } }");
            expect(env.json().readValue("{\"data\":{\"ticks\":{}},\"extensions\":{}}", OBJECT), socket.next().get("payload"), "an event");
            expect("complete", socket.next().get("type"), "completion");

            socket.subscribe("3", "{ unknown }");
            Map<String, Object> error = socket.next();
            expect("error", error.get("type"), error);
            expect(withoutThread(env.post("{ unknown }", EMPTY_HEADER).get("errors")), withoutThread(error.get("payload")), "the errors of a request error");

            // written by hand: the mapper of the test leaves empty values out, as the one of the application does
            socket.sendRaw("{\"type\":\"ping\",\"payload\":{\"list\":[],\"text\":\"\",\"object\":{}}}");
            Map<String, Object> pong = socket.next();
            expect(Map.of("list", List.of(), "text", "", "object", Map.of()), pong.get("payload"), pong);
        }
    }

    private static void apolloEmptyValuesLikeHttp(Env env) throws Exception {
        try (Socket socket = env.connectApollo(EMPTY_HEADER)) {
            socket.init(TOKEN);
            for (String query : EMPTY_VALUE_ANSWERS.keySet()) {
                socket.start("1", query);
                Map<String, Object> data = socket.next();
                expect("data", data.get("type"), data);
                expect(env.post(query, EMPTY_HEADER), data.get("payload"), query);
                expect("complete", socket.next().get("type"), query);
            }
            socket.start("2", "subscription { ticks(count: 1) { number @skip(if: true) } }");
            expect(env.json().readValue("{\"data\":{\"ticks\":{}},\"extensions\":{}}", OBJECT), socket.next().get("payload"), "an event");
            expect("complete", socket.next().get("type"), "completion");

            socket.start("3", "{ unknown }");
            Map<String, Object> error = socket.next();
            expect("error", error.get("type"), error);
            expect(withoutThread(env.post("{ unknown }", EMPTY_HEADER)), withoutThread(error.get("payload")), "a request error");
        }
    }

    // The errors customizer of the scenario notes whether it ran on an event loop, which can differ between two answers to one request.
    private static Object withoutThread(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            map.forEach((key, entry) -> {
                if (!"customizerOnEventLoop".equals(key)) {
                    copy.put(key, withoutThread(entry));
                }
            });
            return copy;
        }
        return value instanceof List<?> list ? list.stream().map(WebSocketTck::withoutThread).toList() : value;
    }

    /** Gives every result, and every event of a subscription, empty extensions. */
    private static final class EmptyExtensions extends SimplePerformantInstrumentation {

        @Override
        public CompletableFuture<ExecutionResult> instrumentExecutionResult(ExecutionResult result,
                InstrumentationExecutionParameters parameters, InstrumentationState state) {
            return CompletableFuture.completedFuture(result.transform(builder -> builder.extensions(Map.of())));
        }
    }

    // The keep-alive is sent to every connection by one task: a client that stops reading must not stop it for the others.
    private static void apolloKeepAliveBesideStalledClient(Env env) throws Exception {
        try (Socket socket = env.connectApollo(); java.net.Socket stalled = stalledClient(env)) {
            socket.init(TOKEN);
            // long enough for the buffers of the connection that is not read to fill
            TimeUnit.SECONDS.sleep(2);
            socket.received.clear();
            for (int i = 0; i < 10; i++) {
                expect("ka", socket.nextMessage().get("type"), "keep-alive " + (i + 1) + " after the other client stopped reading");
            }
            expect(false, stalled.isClosed(), "the client that does not read is still connected");
        }
    }

    // A client on a plain socket that subscribes to large events and never reads.
    private static java.net.Socket stalledClient(Env env) throws IOException {
        URI server = URI.create("http://" + env.authority());
        java.net.Socket socket = new java.net.Socket();
        socket.setReceiveBufferSize(4096);
        socket.connect(new InetSocketAddress(server.getHost(), server.getPort()), (int) TimeUnit.SECONDS.toMillis(SECONDS));
        OutputStream out = socket.getOutputStream();
        out.write(("GET " + APOLLO_PATH + " HTTP/1.1\r\nHost: " + env.authority() + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n"
                + "Sec-WebSocket-Protocol: " + APOLLO_SUBPROTOCOL + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        // as a client does, the frames go once the upgrade is answered
        socket.setSoTimeout((int) TimeUnit.SECONDS.toMillis(SECONDS));
        InputStream in = socket.getInputStream();
        StringBuilder response = new StringBuilder();
        while (!response.toString().endsWith("\r\n\r\n")) {
            int next = in.read();
            if (next < 0) {
                throw new AssertionError("the upgrade was not answered: " + response);
            }
            response.append((char) next);
        }
        frame(out, env.json().writeValueAsString(Map.of("type", "connection_init", "payload", Map.of("token", TOKEN))));
        StringBuilder query = new StringBuilder("subscription { endless {");
        for (int i = 0; i < 900; i++) {
            query.append(" aFieldOfALargeEventWithALongName").append(i).append(": number");
        }
        frame(out, env.json().writeValueAsString(Map.of("id", "1", "type", "start", "payload", Map.of("query", query + " } }"))));
        out.flush();
        return socket;
    }

    // One masked text frame, as a client sends it; a mask of zeros leaves the text as it is.
    private static void frame(OutputStream out, String text) throws IOException {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        out.write(0x81);
        if (data.length < 126) {
            out.write(0x80 | data.length);
        } else {
            out.write(0x80 | 126);
            out.write(data.length >> 8);
            out.write(data.length & 0xff);
        }
        out.write(new byte[4]);
        out.write(data);
    }

    // The interceptor of the guide: a page of another origin is refused, its own origin and a client without one are accepted.
    private static void foreignOriginRefused(Env env, String subprotocol, String path) throws Exception {
        try (Socket foreign = env.open(Map.of("Origin", "https://other.example.net"), subprotocol, path)) {
            foreign.sendInit(TOKEN);
            expect(4403, foreign.awaitClose(), "a connection from another origin");
        }
        for (Map<String, String> headers : List.of(Map.of("Origin", "https://app.example.com"), Map.<String, String>of())) {
            try (Socket socket = env.open(headers, subprotocol, path)) {
                socket.init(TOKEN);
            }
        }
    }

    // One socket cannot complete the operation of another: the id is resolved in the session's own operations only.
    private static void operationIdsArePerConnection(Env env) throws Exception {
        try (Socket owner = env.connect(Map.of()); Socket other = env.connect(Map.of())) {
            owner.init(TOKEN);
            owner.subscribe("1", "subscription { endless { number } }");
            expect("next", owner.next().get("type"), "the first event of the owner");

            other.init(TOKEN);
            other.send(Map.of("id", "1", "type", "complete"));
            other.subscribe("1", "subscription { ticks(count: 1) { number } }");
            expect("next", other.next().get("type"), "the event of the other connection");
            expect("complete", other.next().get("type"), "the completion of the other connection");

            // the owner still receives its events: nothing the other socket did touched its operation
            for (int i = 0; i < 3; i++) {
                expect("next", owner.next().get("type"), "an event of the owner after the other socket completed id 1");
            }
            expect(0, cancelled(env), "streams cancelled while the owner still listens");
        }
    }

    // The deprecated Apollo sub-protocol hands the payload of connection_init to the same interceptors as graphql-transport-ws:
    // the token is accepted, the attributes reach the operations that follow, and connection_ack comes only after the acceptance.
    private static void apolloInitPayloadReachesInterceptor(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            socket.init(TOKEN);
            socket.start("1", "{ connectionUser }");
            Map<String, Object> data = socket.next();
            expect("data", data.get("type"), data);
            expect("1", data.get("id"), data);
            expect("alice", path(data, "payload", "data", "connectionUser"), data);
            expect("complete", socket.next().get("type"), "completion");
        }
    }

    // A connection that the interceptor rejects gets connection_error instead of connection_ack, and is closed with the code of the rejection.
    private static void apolloRejectingInterceptorCloses(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            socket.sendInit("wrong");
            Map<String, Object> error = socket.nextMessage();
            expect("connection_error", error.get("type"), error);
            expect(4403, socket.awaitClose(), "close code of a rejected Apollo connection");
        }
    }

    // The Apollo client sends start right after connection_init, without waiting for connection_ack: the operation waits for the decision.
    private static void apolloStartBeforeAcknowledgement(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            socket.sendInit(TOKEN);
            socket.start("1", "{ connectionUser }");
            expect("connection_ack", socket.nextMessage().get("type"), "the acknowledgement comes first");
            Map<String, Object> data = socket.next();
            expect("alice", path(data, "payload", "data", "connectionUser"), data);
            expect("complete", socket.next().get("type"), "completion");
        }
    }

    // With an interceptor, an operation on a connection that never sent connection_init is refused, so the interceptor cannot be skipped.
    private static void apolloStartWithoutInitRefused(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            socket.start("1", "{ connectionUser }");
            Map<String, Object> error = socket.nextMessage();
            expect("connection_error", error.get("type"), error);
            expect(4401, socket.awaitClose(), "close code of an operation before connection_init");
        }
    }

    // A second connection_init closes the connection with 4429, as for graphql-transport-ws: the interceptors decide once per connection.
    private static void apolloSecondInitCloses(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            socket.init(TOKEN);
            socket.sendInit(TOKEN);
            expect(4429, socket.awaitClose(), "a second connection_init");
        }
    }

    // The Apollo protocol bounds the wait for connection_init with the setting of graphql-transport-ws, and closes the same way: 4408.
    private static void apolloInitTimeoutConfigured(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            expect(4408, socket.awaitClose(), "an Apollo connection that never sent connection_init, with a timeout of 1s");
        }
    }

    // A document over the limit on fragment definitions is an error of its operation; the connection goes on.
    private static void fragmentDefinitionsOverLimit(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            int id = 0;
            for (String type : List.of("query", "subscription")) {
                socket.subscribe(Integer.toString(++id), type + " { ...A } " + TWO_FRAGMENTS);
                Map<String, Object> error = socket.next();
                expect("error", error.get("type"), error);
                expect(Integer.toString(id), error.get("id"), error);
                expect("maximum number of fragment definitions exceeded 2 > 1", firstError(error).get("message"), error);
                // the classification and the rest of the error are those of the answer over HTTP
                Object overHttp = env.post("{ ...A } " + TWO_FRAGMENTS, Map.of()).get("errors");
                expect(withoutThread(overHttp), withoutThread(error.get("payload")), type);
            }
            socket.subscribe("3", "{ ...A } fragment A on Query { __typename }");
            Map<String, Object> next = socket.next();
            expect("next", next.get("type"), next);
            expect("Query", path(next, "payload", "data", "__typename"), next);
        }
    }

    private static void apolloFragmentDefinitionsOverLimit(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            socket.sendInit(TOKEN);
            socket.nextRaw();
            socket.start("1", "subscription { ...A } " + TWO_FRAGMENTS);
            String error = socket.nextRaw();
            expect(true, error.startsWith("{\"type\":\"error\",\"id\":\"1\"")
                    && error.contains("maximum number of fragment definitions exceeded 2 > 1"), error);
        }
    }

    // A query that the client stops while its resolver runs counts until the resolver returns.
    private static void stoppedOperationCounts(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "{ held }");
            Wire.until(true, () -> operations(env).contains("held"), Duration.ofSeconds(SECONDS), "the resolver started");
            socket.send(Map.of("id", "1", "type", "complete"));
            socket.subscribe("2", "{ __typename }");
            Map<String, Object> refused = socket.next();
            expect("error", refused.get("type"), refused);
            expect(true, refused.toString().contains("TOO_MANY_OPERATIONS"), refused);
            // longer than the resolver sleeps
            Thread.sleep(6000);
            socket.subscribe("3", "{ __typename }");
            expect("next", socket.next().get("type"), "the operation after the resolver returned");
        }
    }

    // An operation beyond the limit of the connection is answered with an error of its id; an ended one makes room.
    private static void operationsOverLimit(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            for (String id : List.of("1", "2")) {
                socket.subscribe(id, "subscription { endless { number } }");
                expect("next", answerFor(socket, id).get("type"), "the first event of " + id);
            }
            socket.subscribe("3", "{ __typename }");
            Map<String, Object> error = answerFor(socket, "3");
            expect("error", error.get("type"), error);
            expect("3", error.get("id"), error);
            expect("This connection already runs 2 operations, the most it may.", firstError(error).get("message"), error);
            expect("TOO_MANY_OPERATIONS", path(firstError(error), "extensions", "code"), error);
            socket.send(Map.of("id", "1", "type", "complete"));
            awaitCancelled(env, 1);
            socket.subscribe("3", "{ __typename }");
            Map<String, Object> next = answerFor(socket, "3");
            expect("next", next.get("type"), next);
            expect("Query", path(next, "payload", "data", "__typename"), next);
        }
    }

    private static void apolloOperationsOverLimit(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            socket.init(TOKEN);
            for (String id : List.of("1", "2")) {
                socket.start(id, "subscription { endless { number } }");
                expect("data", answerFor(socket, id).get("type"), "the first event of " + id);
            }
            socket.start("3", "{ __typename }");
            Map<String, Object> error = answerFor(socket, "3");
            expect("error", error.get("type"), error);
            expect(true, error.toString().contains("This connection already runs 2 operations, the most it may.")
                    && error.toString().contains("TOO_MANY_OPERATIONS"), error);
        }
    }

    // The next message of one operation: the events of the streams that run come between.
    private static Map<String, Object> answerFor(Socket socket, String id) throws Exception {
        Map<String, Object> message = socket.next();
        while (!id.equals(message.get("id"))) {
            message = socket.next();
        }
        return message;
    }

    // A client that never reads is closed and its stream cancelled. How long the buffers of the connection take to fill
    // differs from host to host, so nothing here depends on it.
    private static void unreadAnswersClose(Env env) throws Exception {
        try (java.net.Socket stalled = stalledClient(env)) {
            awaitCancelled(env, 1);
        }
    }

    // A document over the limit on its size is an error of its operation; the connection goes on.
    private static void documentTokensOverLimit(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            int id = 0;
            for (String type : List.of("query", "subscription")) {
                socket.subscribe(Integer.toString(++id), type + " { a: __typename b: __typename }");
                Map<String, Object> error = socket.next();
                expect("error", error.get("type"), error);
                expect(Integer.toString(id), error.get("id"), error);
                expect("maximum number of tokens in a document exceeded, the limit is 5", firstError(error).get("message"), error);
                // the classification and the rest of the error are those of the answer over HTTP
                Object overHttp = env.post("{ a: __typename b: __typename }", Map.of()).get("errors");
                expect(withoutThread(overHttp), withoutThread(error.get("payload")), type);
            }
            socket.subscribe("3", "{ __typename }");
            Map<String, Object> next = socket.next();
            expect("next", next.get("type"), next);
            expect("Query", path(next, "payload", "data", "__typename"), next);
        }
    }

    private static void apolloDocumentTokensOverLimit(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            socket.sendInit(TOKEN);
            socket.nextRaw();
            socket.start("1", "subscription { a: __typename b: __typename }");
            String error = socket.nextRaw();
            expect(true, error.startsWith("{\"type\":\"error\",\"id\":\"1\"")
                    && error.contains("maximum number of tokens in a document exceeded, the limit is 5"), error);
        }
    }

    // The messages of the Apollo protocol are the ones that micronaut-graphql 4.8.0 sent, character for character: an acknowledgement,
    // a result, a null-only result, an operation that does not validate, and a subscription whose publisher fails.
    private static void apolloWireFormat(Env env) throws Exception {
        List<String> received = new ArrayList<>();
        try (Socket socket = env.connectApollo()) {
            socket.sendInit(TOKEN);
            received.add(socket.nextRaw());
            socket.start("1", "{ number }");
            socket.start("2", "{ nothing }");
            socket.start("3", "{ doesNotExist }");
            socket.start("4", "subscription { failing { number } }");
            for (int i = 0; i < 7; i++) {
                received.add(socket.nextRaw());
            }
        }
        // the operations run one after the other on the connection's executor, so compare by operation
        List<String> ordered = new ArrayList<>(received.subList(0, 1));
        for (String id : List.of("1", "2", "3", "4")) {
            received.stream().skip(1).filter(message -> message.contains("\"id\":\"" + id + "\"")).forEach(ordered::add);
        }
        expect(List.of(
                "{\"type\":\"connection_ack\"}",
                "{\"type\":\"data\",\"id\":\"1\",\"payload\":{\"data\":{\"number\":1}}}",
                "{\"type\":\"complete\",\"id\":\"1\"}",
                "{\"type\":\"data\",\"id\":\"2\",\"payload\":{\"data\":{\"nothing\":null}}}",
                "{\"type\":\"complete\",\"id\":\"2\"}",
                "{\"type\":\"error\",\"id\":\"3\",\"payload\":{\"errors\":[{\"message\":\"Validation error (FieldUndefined@[doesNotExist]) : Field 'doesNotExist' in type 'Query' is undefined\",\"locations\":[{\"line\":1,\"column\":3}],\"extensions\":{\"stream\":\"customized\",\"classification\":\"ValidationError\"}}]}}",
                "{\"type\":\"complete\",\"id\":\"3\"}",
                "{\"type\":\"error\",\"id\":\"4\"}"), ordered, "the Apollo messages");
    }

    // A stop of a running subscription is answered with complete, and the events that were already on their way come before it.
    private static void apolloWireFormatStop(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            socket.init(TOKEN);
            socket.start("1", "subscription { endless { number } }");
            expect("{\"type\":\"data\",\"id\":\"1\",\"payload\":{\"data\":{\"endless\":{\"number\":0}}}}", socket.nextRaw(), "the first event");
            socket.send(Map.of("id", "1", "type", "stop"));
            String message = socket.nextRaw();
            while (message.startsWith("{\"type\":\"data\"")) {
                message = socket.nextRaw();
            }
            expect("{\"type\":\"complete\",\"id\":\"1\"}", message, "the answer to stop");
        }
    }

    // A message that is not JSON is answered with connection_error and no payload, and the connection stays open.
    private static void apolloWireFormatUnparseable(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            socket.init(TOKEN);
            socket.sendRaw("not json");
            expect("{\"type\":\"connection_error\"}", socket.nextRaw(), "the answer to a message that does not parse");
            socket.start("1", "{ number }");
            expect("{\"type\":\"data\",\"id\":\"1\",\"payload\":{\"data\":{\"number\":1}}}", socket.nextRaw(), "an operation after it");
        }
    }

    // A mutation over the Apollo protocol is refused, as it was when micronaut-graphql invoked it with the upgrade request, a GET: the upgrade
    // is a GET that a page of another site can start with the cookies of the user, and the library checks no origin. The client is told with an
    // error message that has the id of the operation, and the operation does not run; a query of the connection still does.
    private static void apolloMutationRefused(Env env) throws Exception {
        try (Socket socket = env.connectApollo()) {
            socket.init(TOKEN);
            socket.start("1", "mutation { status(id: \"m1\") }");
            expect("{\"type\":\"error\",\"id\":\"1\",\"payload\":{\"errors\":[{\"message\":\"A mutation cannot be executed over the Apollo protocol. "
                    + "Send it with POST.\",\"extensions\":{\"code\":\"METHOD_NOT_ALLOWED\"}}]}}", socket.nextRaw(), "the refusal of the mutation");
            socket.start("2", "{ number }");
            expect("{\"type\":\"data\",\"id\":\"2\",\"payload\":{\"data\":{\"number\":1}}}", socket.nextRaw(), "a query after it");
            expect("{\"type\":\"complete\",\"id\":\"2\"}", socket.nextRaw(), "the completion of the query");
        }
    }

    private static void rejectingInterceptorCloses(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.sendInit("wrong");
            expect(4403, socket.awaitClose(), "close code of a rejected connection");
        }
    }

    private static void acceptingInterceptorAttributes(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "{ connectionUser }");
            Map<String, Object> next = socket.next();
            expect("alice", path(next, "payload", "data", "connectionUser"), next);
            expect("complete", socket.next().get("type"), "completion");
        }
    }

    // A data object that holds only a null field is a payload of its own: the next message carries it with the field set to null.
    private static void nullOnlyDataKeepsPayload(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "{ nothing }");
            Map<String, Object> next = socket.next();
            expect("next", next.get("type"), next);
            Object payload = next.get("payload");
            if (!(payload instanceof Map<?, ?> map) || !(map.get("data") instanceof Map<?, ?> data) || !data.containsKey("nothing") || data.get("nothing") != null) {
                throw new AssertionError("the payload of the next message must hold data {nothing=null}: " + next);
            }
            expect("complete", socket.next().get("type"), "completion");
        }
    }

    // A resolver reads the transport of the execution state: WEBSOCKET for an operation over graphql-transport-ws, HTTP for a POST.
    private static void transportPerEntry(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "{ transport }");
            Map<String, Object> next = socket.next();
            expect("WEBSOCKET", path(next, "payload", "data", "transport"), next);
            expect("complete", socket.next().get("type"), "completion");
        }
        HttpResponse<String> response = env.client.send(HttpRequest.newBuilder(URI.create("http://" + env.authority + "/graphql"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"{ transport }\"}")).build(), HttpResponse.BodyHandlers.ofString());
        Map<String, Object> body = env.json.readValue(response.body(), OBJECT);
        expect("HTTP", path(body, "data", "transport"), body);
    }

    // The events are resolved off the event loop although their source emits on a thread that declares itself one, and
    // the child fields see the upgrade request in the propagated context.
    private static void eventsOffEventLoopWithContext(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of("X-Tck", "hello"))) {
            socket.init(TOKEN);
            socket.subscribe("1", "subscription { ticks(count: 3) { number sourceNonBlocking onEventLoop requestHeader } }");
            for (int i = 0; i < 3; i++) {
                Map<String, Object> next = socket.next();
                expect(i, path(next, "payload", "data", "ticks", "number"), next);
                expect(true, path(next, "payload", "data", "ticks", "sourceNonBlocking"), "the source of the events emits on a non-blocking thread: " + next);
                expect(false, path(next, "payload", "data", "ticks", "onEventLoop"), next);
                expect("hello", path(next, "payload", "data", "ticks", "requestHeader"), next);
            }
            expect("complete", socket.next().get("type"), "completion");
        }
    }

    // Every operation of a connection, a query or a subscription whose events are resolved on the executor, sees the upgrade
    // request of its connection in the propagated context, the one after the other on one connection.
    private static void operationsShareUpgradeRequest(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of("X-Tck", "hello"))) {
            socket.init(TOKEN);
            socket.subscribe("1", "{ requestHeader }");
            Map<String, Object> first = socket.next();
            expect("hello", path(first, "payload", "data", "requestHeader"), first);
            expect("complete", socket.next().get("type"), "completion of the query");
            socket.subscribe("2", "subscription { ticks(count: 2) { requestHeader } }");
            for (int i = 0; i < 2; i++) {
                Map<String, Object> next = socket.next();
                expect("hello", path(next, "payload", "data", "ticks", "requestHeader"), next);
            }
            expect("complete", socket.next().get("type"), "completion of the subscription");
            socket.subscribe("3", "{ requestHeader }");
            Map<String, Object> last = socket.next();
            expect("hello", path(last, "payload", "data", "requestHeader"), last);
            expect("complete", socket.next().get("type"), "completion of the second query");
        }
    }

    // A query over the socket: its resolver sleeps, which would stall the event loop if it ran there.
    private static void blockingResolverOffEventLoop(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "{ onEventLoop }");
            Map<String, Object> next = socket.next();
            expect(false, path(next, "payload", "data", "onEventLoop"), next);
            expect("complete", socket.next().get("type"), "completion");
        }
    }

    // The loader of a subscription operation has caching off: a key that two fields load reaches the batch function twice.
    private static void subscriptionLoaderCachingOff(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "subscription { ticks(count: 1) { echo echoAgain } }");
            Map<String, Object> next = socket.next();
            expect("e1", path(next, "payload", "data", "ticks", "echo"), next);
            expect("e1", path(next, "payload", "data", "ticks", "echoAgain"), next);
            expect("complete", socket.next().get("type"), "completion");
            socket.subscribe("2", "{ echoLoaderKeys }");
            Map<String, Object> keys = socket.next();
            expect(2, path(keys, "payload", "data", "echoLoaderKeys"), keys);
        }
    }

    private static void completeCancels(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "subscription { endless { number } }");
            expect("next", socket.next().get("type"), "the first event");
            expect(0, cancelled(env), "streams cancelled before complete");
            socket.send(Map.of("id", "1", "type", "complete"));
            awaitCancelled(env, 1);
        }
    }

    private static void closeCancels(Env env) throws Exception {
        Socket socket = env.connect(Map.of());
        socket.init(TOKEN);
        socket.subscribe("1", "subscription { endless { number } }");
        socket.subscribe("2", "subscription { endless { number } }");
        expect("next", socket.next().get("type"), "the first event");
        expect(0, cancelled(env), "streams cancelled before close");
        socket.close();
        awaitCancelled(env, 2);
    }

    // A connection that drops without the closing handshake ends the session the same way a close does.
    private static void abortCancels(Env env) throws Exception {
        Socket socket = env.connect(Map.of());
        socket.init(TOKEN);
        socket.subscribe("1", "subscription { endless { number } }");
        expect("next", socket.next().get("type"), "the first event");
        expect(0, cancelled(env), "streams cancelled before the connection drops");
        socket.abort();
        awaitCancelled(env, 1);
    }

    // An operation that completed by itself leaves the session's operations: its id is free again, and the same
    // connection can run another operation under it, repeatedly.
    private static void finishedOperationFreesId(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            for (int round = 0; round < 3; round++) {
                socket.subscribe("1", "subscription { ticks(count: 1) { number } }");
                expect("next", socket.next().get("type"), "the event of round " + round);
                expect("complete", socket.next().get("type"), "the completion of round " + round);
            }
        }
    }

    // A stream that completed by itself is no longer the session's: closing the connection cancels only what still runs.
    private static void finishedOperationIsNotCancelled(Env env) throws Exception {
        Socket socket = env.connect(Map.of());
        socket.init(TOKEN);
        socket.subscribe("1", "subscription { tracked(count: 2, operation: \"1\") { number } }");
        expect("next", socket.next().get("type"), "the first event");
        expect("next", socket.next().get("type"), "the second event");
        expect("complete", socket.next().get("type"), "the completion");
        socket.subscribe("2", "subscription { tracked(count: 1000000, operation: \"2\") { number } }");
        expect("next", socket.next().get("type"), "the first event of the running stream");
        expect(List.of(), cancelledOperations(env), "operations cancelled before the connection closes");
        socket.close();
        awaitCancelledOperations(env, List.of("2"));
    }

    // The payload of a subscribe message carries variables and an operation name, as the HTTP body does.
    private static void subscribeWithVariablesAndOperationName(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            String document = "subscription First($n: Int!) { ticks(count: $n) { number } } subscription Second { ticks(count: 1) { number } }";
            socket.send(Map.of("id", "1", "type", "subscribe", "payload",
                    Map.of("query", document, "variables", Map.of("n", 2), "operationName", "First")));
            for (int i = 0; i < 2; i++) {
                Map<String, Object> next = socket.next();
                expect(i, path(next, "payload", "data", "ticks", "number"), next);
            }
            expect("complete", socket.next().get("type"), "completion of the first operation");
            socket.send(Map.of("id", "2", "type", "subscribe", "payload", Map.of("query", document, "operationName", "Second")));
            Map<String, Object> next = socket.next();
            expect(0, path(next, "payload", "data", "ticks", "number"), next);
            expect("complete", socket.next().get("type"), "completion of the second operation");
        }
    }

    // graphql.graphql-ws.path moves the endpoint: the configured path speaks the protocol, the default path is gone.
    private static void configuredPath(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "subscription { ticks(count: 1) { number } }");
            expect("next", socket.next().get("type"), "the event on the configured path");
            expect("complete", socket.next().get("type"), "the completion on the configured path");
        }
        try {
            new Env(env.client, env.json, env.authority, "/graphql-ws").connect(Map.of()).close();
        } catch (ExecutionException | TimeoutException expected) {
            return;
        }
        throw new AssertionError("the default path still accepts a WebSocket after graphql.graphql-ws.path moved it");
    }

    // graphql.graphql-ws.connection-init-wait-timeout closes a connection that sends no connection_init in time.
    private static void initTimeoutConfigured(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            expect(4408, socket.awaitClose(), "a connection that never sent connection_init, with a timeout of 1s");
        }
    }

    // Clients on their own connections subscribe at the same time, each with a header of its own: every event of a client
    // shows its own header and the numbers of its own stream, in order, whatever the other streams do.
    private static void concurrentSubscriptionsAreIsolated(Env env) throws Exception {
        int clients = 8;
        int events = 20;
        ExecutorService pool = Executors.newFixedThreadPool(clients);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int client = 0; client < clients; client++) {
                String header = "client-" + client;
                futures.add(pool.submit(() -> {
                    try (Socket socket = env.connect(Map.of("X-Tck", header))) {
                        socket.init(TOKEN);
                        socket.subscribe("1", "subscription { ticks(count: " + events + ") { number requestHeader } }");
                        for (int i = 0; i < events; i++) {
                            Map<String, Object> next = socket.next();
                            expect(i, path(next, "payload", "data", "ticks", "number"), header + ": " + next);
                            expect(header, path(next, "payload", "data", "ticks", "requestHeader"), next);
                        }
                        expect("complete", socket.next().get("type"), header + ": completion");
                    }
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get(SECONDS, TimeUnit.SECONDS);
            }
        } catch (ExecutionException e) {
            if (e.getCause() instanceof AssertionError error) {
                throw error;
            }
            throw e;
        } finally {
            pool.shutdownNow();
        }
    }

    private static void protocolErrors(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.subscribe("1", "{ onEventLoop }");
            expect(4401, socket.awaitClose(), "subscribe before connection_init");
        }
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.sendInit(TOKEN);
            expect(4429, socket.awaitClose(), "a second connection_init");
        }
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.sendRaw("not json");
            expect(4400, socket.awaitClose(), "a message that is not JSON");
        }
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "subscription { endless { number } }");
            socket.subscribe("1", "subscription { endless { number } }");
            expect(4409, socket.awaitClose(), "the same id twice on one connection");
        }
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "{ doesNotExist }");
            Map<String, Object> error = socket.next();
            expect("error", error.get("type"), "a query that does not validate: " + error);
        }
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            String two = "query A { onEventLoop } query B { onEventLoop }";
            socket.send(Map.of("id", "1", "type", "subscribe", "payload", Map.of("query", two, "operationName", "Unknown")));
            Map<String, Object> unknown = socket.next();
            expect("error", unknown.get("type"), "an unknown operation name: " + unknown);
            expect("Unknown operation named 'Unknown'.", Wire.path(unknown, "payload", 0, "message"), unknown);
            socket.subscribe("2", two);
            Map<String, Object> missing = socket.next();
            expect("error", missing.get("type"), "no operation name for two operations: " + missing);
            expect("Must provide operation name if query contains multiple operations.", Wire.path(missing, "payload", 0, "message"), missing);
        }
    }

    // A publisher that fails with an exception that has no mapper ends the operation with the generic error, which the
    // customizers of the final list see, and the message of the exception never reaches the client.
    private static void publisherErrorUnmapped(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "subscription { failing { number } }");
            Map<String, Object> error = socket.next();
            expect("error", error.get("type"), error);
            expect("1", error.get("id"), error);
            Map<String, Object> first = firstError(error);
            expect("Internal server error", first.get("message"), error);
            expect("INTERNAL_ERROR", path(first, "extensions", "code"), error);
            expect("customized", path(first, "extensions", "stream"), error);
            expect(false, error.toString().contains(SECRET), "the error leaks the message of the exception: " + error);
        }
    }

    // A publisher that fails with a mapped exception sends the mapped error.
    private static void publisherErrorMapped(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "subscription { failingMapped { number } }");
            Map<String, Object> error = socket.next();
            expect("error", error.get("type"), error);
            Map<String, Object> first = firstError(error);
            expect("tick failed", first.get("message"), error);
            expect("TICK_FAILED", path(first, "extensions", "code"), error);
            expect("customized", path(first, "extensions", "stream"), error);
        }
    }

    // A value that the type of its field cannot write fails the field with an error that does not show the value, on every transport.
    private static void unwritableValues(Env env) throws Exception {
        expectWithoutValue("shade", env.post("{ shade }", Map.of()));
        expectWithoutValue("shade", env.get("{ shade }"));
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            for (String field : List.of("shade", "shades")) {
                socket.subscribe(field, ("shades".equals(field) ? "subscription" : "query") + " { " + field + " }");
                Map<String, Object> next = socket.next();
                expect("next", next.get("type"), next);
                expectWithoutValue(field, next.get("payload"));
                expect("complete", socket.next().get("type"), field);
            }
        }
        try (Socket socket = env.connectApollo()) {
            socket.init(TOKEN);
            for (String field : List.of("shade", "shades")) {
                socket.start(field, ("shades".equals(field) ? "subscription" : "query") + " { " + field + " }");
                // this protocol answers a result that has an error with an "error" message, which carries the whole result
                Map<String, Object> error = socket.next();
                expect("error", error.get("type"), error);
                expectWithoutValue(field, error.get("payload"));
                expect("complete", socket.next().get("type"), field);
            }
        }
    }

    private static void expectWithoutValue(String field, Object response) {
        expect(false, String.valueOf(response).contains(SECRET), "the error shows the value: " + response);
        Object errors = response instanceof Map<?, ?> map ? map.get("errors") : null;
        if (!(errors instanceof List<?> list) || list.size() != 1 || !(list.get(0) instanceof Map<?, ?> error)) {
            throw new AssertionError("expected one error: " + response);
        }
        expect("Can't serialize value (/" + field + ") : the value could not be written as the type of the field",
                error.get("message"), response);
        expect(List.of(field), error.get("path"), response);
    }

    // The result of an event that has errors is a response of its own: the customizers of the final list see its errors.
    private static void eventErrorsCustomized(Env env) throws Exception {
        try (Socket socket = env.connect(Map.of())) {
            socket.init(TOKEN);
            socket.subscribe("1", "subscription { brokenEvent { number broken } }");
            Map<String, Object> next = socket.next();
            expect("next", next.get("type"), next);
            expect(1, path(next, "payload", "data", "brokenEvent", "number"), next);
            Map<String, Object> first = firstError(next);
            expect("Internal server error", first.get("message"), next);
            expect("INTERNAL_ERROR", path(first, "extensions", "code"), next);
            expect("customized", path(first, "extensions", "stream"), next);
            expect(false, next.toString().contains(SECRET), "the error leaks the message of the exception: " + next);
            expect("complete", socket.next().get("type"), "completion");
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstError(Map<String, Object> message) {
        Object errors = message.get("payload") instanceof Map<?, ?> payload ? payload.get("errors") : message.get("payload");
        if (!(errors instanceof List<?> list) || list.isEmpty() || !(list.get(0) instanceof Map<?, ?> first)) {
            throw new AssertionError("expected a list of errors in the payload: " + message);
        }
        return (Map<String, Object>) first;
    }

    @SuppressWarnings("unchecked")
    private static List<String> operations(Env env) throws IOException, InterruptedException {
        HttpResponse<String> response = env.client.send(HttpRequest.newBuilder(URI.create("http://" + env.authority + "/graphql"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"{ cancelledOperations }\"}")).build(), HttpResponse.BodyHandlers.ofString());
        Map<String, Object> body = env.json.readValue(response.body(), OBJECT);
        return (List<String>) path(body, "data", "cancelledOperations");
    }

    private static int cancelled(Env env) throws IOException, InterruptedException {
        HttpResponse<String> response = env.client.send(HttpRequest.newBuilder(URI.create("http://" + env.authority + "/graphql"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"{ cancelledStreams }\"}")).build(), HttpResponse.BodyHandlers.ofString());
        Map<String, Object> body = env.json.readValue(response.body(), OBJECT);
        return ((Number) path(body, "data", "cancelledStreams")).intValue();
    }

    @SuppressWarnings("unchecked")
    private static List<String> cancelledOperations(Env env) throws IOException, InterruptedException {
        HttpResponse<String> response = env.client.send(HttpRequest.newBuilder(URI.create("http://" + env.authority + "/graphql"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"{ cancelledOperations }\"}")).build(), HttpResponse.BodyHandlers.ofString());
        Map<String, Object> body = env.json.readValue(response.body(), OBJECT);
        return (List<String>) path(body, "data", "cancelledOperations");
    }

    private static void awaitCancelledOperations(Env env, List<String> expected) throws Exception {
        Wire.until(expected, () -> cancelledOperations(env), Duration.ofSeconds(SECONDS), "operations cancelled");
        // negative check: a late or repeated cancel has no condition to wait on, so give it 200 ms to show up
        Thread.sleep(200);
        expect(expected, cancelledOperations(env), "operations cancelled, a moment later");
    }

    private static void awaitCancelled(Env env, int expected) throws Exception {
        Wire.until(expected, () -> cancelled(env), Duration.ofSeconds(SECONDS), "streams cancelled");
        // negative check: a repeated cancel has no condition to wait on, so give it 200 ms to show up
        Thread.sleep(200);
        expect(expected, cancelled(env), "streams cancelled, a moment later");
    }

    private static final Argument<Map<String, Object>> OBJECT = Argument.mapOf(String.class, Object.class);

    @SuppressWarnings("unchecked")
    private static Object path(Map<String, Object> message, String... keys) {
        Object current = message;
        for (String key : keys) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = ((Map<String, Object>) map).get(key);
        }
        return current;
    }

    private static void expect(Object expected, Object actual, Object context) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected <" + expected + "> but was <" + actual + ">: " + context);
        }
    }

    private record Env(HttpClient client, JsonMapper json, String authority, String path) {

        Socket connect(Map<String, String> headers) throws Exception {
            return open(headers, SUBPROTOCOL, path);
        }

        Socket connectApollo() throws Exception {
            return connectApollo(Map.of());
        }

        Socket connectApollo(Map<String, String> headers) throws Exception {
            return open(headers, APOLLO_SUBPROTOCOL, APOLLO_PATH);
        }

        /** @return the answer of {@code POST /graphql} to the query, as {@code application/json} */
        Map<String, Object> post(String query, Map<String, String> headers) throws Exception {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://" + authority + "/graphql"))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("query", query))));
            headers.forEach(request::header);
            String body = client.send(request.build(), HttpResponse.BodyHandlers.ofString()).body();
            return json.readValue(body, OBJECT);
        }

        /** @return the answer of {@code GET /graphql} to the query, as {@code application/json} */
        Map<String, Object> get(String query) throws Exception {
            URI uri = URI.create("http://" + authority + "/graphql?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
            HttpRequest request = HttpRequest.newBuilder(uri).header("Accept", "application/json").GET().build();
            return json.readValue(client.send(request, HttpResponse.BodyHandlers.ofString()).body(), OBJECT);
        }

        private Socket open(Map<String, String> headers, String subprotocol, String uriPath) throws Exception {
            Socket socket = new Socket(json);
            WebSocket.Builder builder = client.newWebSocketBuilder().subprotocols(subprotocol);
            headers.forEach(builder::header);
            socket.webSocket = builder.buildAsync(URI.create("ws://" + authority + uriPath), socket.listener)
                    .get(SECONDS, TimeUnit.SECONDS);
            return socket;
        }
    }

    /** A client connection: the messages it received are queued, a close is the last entry. */
    private static final class Socket implements AutoCloseable {

        private final JsonMapper json;
        private final BlockingQueue<Object> received = new LinkedBlockingQueue<>();
        private final Listener listener = new Listener();
        private volatile WebSocket webSocket;
        private volatile boolean closed;

        Socket(JsonMapper json) {
            this.json = json;
        }

        /** Sends connection_init and waits for the acknowledgement, as a client must before it subscribes. */
        void init(String token) throws Exception {
            sendInit(token);
            Object entry = received.poll(SECONDS, TimeUnit.SECONDS);
            if (!(entry instanceof String text) || !"connection_ack".equals(json.readValue(text, OBJECT).get("type"))) {
                throw new AssertionError("expected connection_ack but received " + entry);
            }
        }

        void sendInit(String token) throws Exception {
            send(Map.of("type", "connection_init", "payload", Map.of("token", token)));
        }

        void subscribe(String id, String query) throws Exception {
            send(Map.of("id", id, "type", "subscribe", "payload", Map.of("query", query)));
        }

        /** The Apollo counterpart of {@link #subscribe}: the message that starts an operation is {@code start}. */
        void start(String id, String query) throws Exception {
            send(Map.of("id", id, "type", "start", "payload", Map.of("query", query)));
        }

        void send(Map<String, Object> message) throws Exception {
            sendRaw(json.writeValueAsString(message));
        }

        void sendRaw(String text) throws Exception {
            webSocket.sendText(text, true).get(SECONDS, TimeUnit.SECONDS);
        }

        /** @return the next message that is not the acknowledgement of the connection */
        Map<String, Object> next() throws Exception {
            while (true) {
                Map<String, Object> message = nextMessage();
                if (!"connection_ack".equals(message.get("type"))) {
                    return message;
                }
            }
        }

        /** @return the text of the next message, as the server wrote it */
        String nextRaw() throws Exception {
            Object entry = received.poll(SECONDS, TimeUnit.SECONDS);
            if (entry == null) {
                throw new AssertionError("no message in " + SECONDS + " seconds");
            }
            if (entry instanceof Integer code) {
                throw new AssertionError("the connection closed with " + code + " while a message was expected");
            }
            return (String) entry;
        }

        /** @return the next message, the acknowledgement of the connection included */
        Map<String, Object> nextMessage() throws Exception {
            Object entry = received.poll(SECONDS, TimeUnit.SECONDS);
            if (entry == null) {
                throw new AssertionError("no message in " + SECONDS + " seconds");
            }
            if (entry instanceof Integer code) {
                throw new AssertionError("the connection closed with " + code + " while a message was expected");
            }
            return json.readValue((String) entry, OBJECT);
        }

        /** @return the close code, once the server closed the connection */
        int awaitClose() throws Exception {
            while (true) {
                Object entry = received.poll(SECONDS, TimeUnit.SECONDS);
                if (entry == null) {
                    throw new AssertionError("the connection was not closed in " + SECONDS + " seconds");
                }
                if (entry instanceof Integer code) {
                    return code;
                }
            }
        }

        void abort() {
            closed = true;
            webSocket.abort();
        }

        @Override
        public void close() {
            if (webSocket != null && !closed) {
                closed = true;
                try {
                    webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(SECONDS, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                    webSocket.abort();
                }
            }
        }

        private final class Listener implements WebSocket.Listener {

            private final StringBuilder partial = new StringBuilder();

            @Override
            public void onOpen(WebSocket socket) {
                socket.request(1);
            }

            @Override
            public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
                partial.append(data);
                if (last) {
                    received.add(partial.toString());
                    partial.setLength(0);
                }
                socket.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
                received.add(statusCode);
                return null;
            }

            @Override
            public void onError(WebSocket socket, Throwable error) {
                received.add(1006);
            }
        }
    }

}
