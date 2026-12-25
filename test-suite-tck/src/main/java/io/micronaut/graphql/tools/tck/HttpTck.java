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

import io.micronaut.context.ApplicationContext;
import io.micronaut.core.type.Argument;
import io.micronaut.json.JsonMapper;
import io.micronaut.runtime.server.EmbeddedServer;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * The end-to-end checks of the HTTP transport, run by each example suite against its own fixtures of the scenario
 * {@code http}: GET queries with variables and an operation name, the per-request context, and concurrent requests whose
 * contexts and DataLoader registries must never meet, and the media types and statuses of the responses, the refusal of a mutation over GET, and the refusal of every GET when the library's GET route is off. A real client talks to the running application; each check starts
 * the application of its own. The data-driven POST cases of the scenario run in {@link Tck}.
 */
public final class HttpTck {

    private static final long SECONDS = 30;
    private static final int THREADS = 16;
    private static final int ROUNDS = 25;

    private static final List<String> CHECKS = List.of(
            "get-query",
            "get-query-with-variables-and-operation-name",
            "context-per-request",
            "configured-path",
            "concurrent-requests-are-isolated",
            "media-type-negotiation",
            "media-type-negotiation-without-upload",
            "request-errors-status",
            "request-errors-status-without-upload",
            "multipart-media-type",
            "get-mutation-method-not-allowed",
            "get-disabled",
            "get-disabled-configured-path",
            "get-disabled-path-without-leading-slash",
            "get-disabled-path-with-trailing-slash",
            "operation-failure-status",
            "operation-failure-status-default");

    private static final Argument<Map<String, Object>> OBJECT = Argument.mapOf(String.class, Object.class);

    private static final String CONFIGURED_PATH = "/api/graphql";

    private HttpTck() {
    }

    private static Map<String, Object> properties(String check) {
        if (check.startsWith("operation-failure-status")) {
            // the fixtures of the scenario protection: a stalled field that only the execution timeout ends
            Map<String, Object> failing = Tck.applicationProperties("protection");
            if (check.equals("operation-failure-status")) {
                failing.put("micronaut.graphql.tools.http.execution-timeout-status", 504);
            }
            return failing;
        }
        Map<String, Object> properties = Tck.applicationProperties("http");
        if ("configured-path".equals(check) || "get-disabled-configured-path".equals(check)) {
            properties.put("graphql.path", CONFIGURED_PATH);
        }
        if ("get-disabled-path-without-leading-slash".equals(check)) {
            properties.put("graphql.path", "graphql");
        } else if ("get-disabled-path-with-trailing-slash".equals(check)) {
            properties.put("graphql.path", "/graphql/");
        }
        if (check.startsWith("get-disabled")) {
            properties.put("micronaut.graphql.tools.http.get.enabled", false);
            properties.put("graphql.graphql-ws.enabled", true);
        }
        if (check.endsWith("-without-upload")) {
            properties.put("micronaut.graphql.tools.upload.enabled", false);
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
        try (ApplicationContext context = ApplicationContext.builder().properties(properties(check)).start();
             HttpClient client = HttpClient.newHttpClient()) {
            EmbeddedServer server = context.getBean(EmbeddedServer.class).start();
            Env env = new Env(client, context.getBean(JsonMapper.class), "http://" + server.getHost() + ":" + server.getPort() + (check.endsWith("configured-path") ? CONFIGURED_PATH : "/graphql"));
            switch (check) {
                case "get-query" -> getQuery(env);
                case "get-query-with-variables-and-operation-name" -> getWithVariablesAndOperationName(env);
                case "context-per-request" -> contextPerRequest(env);
                case "configured-path" -> configuredPath(env, "http://" + server.getHost() + ":" + server.getPort());
                case "media-type-negotiation", "media-type-negotiation-without-upload" -> mediaTypeNegotiation(env);
                case "request-errors-status", "request-errors-status-without-upload" -> requestErrorsStatus(env);
                case "multipart-media-type" -> multipartMediaType(env);
                case "get-mutation-method-not-allowed" -> getMutationMethodNotAllowed(env);
                case "get-disabled" -> getDisabled(env, server.getHost() + ":" + server.getPort());
                case "get-disabled-configured-path" -> getDisabledConfiguredPath(env, "http://" + server.getHost() + ":" + server.getPort());
                case "get-disabled-path-without-leading-slash", "get-disabled-path-with-trailing-slash" -> getDisabledSpelledPath(env);
                case "operation-failure-status" -> operationFailureStatus(env, true);
                case "operation-failure-status-default" -> operationFailureStatus(env, false);
                default -> concurrentRequestsAreIsolated(env);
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

    private static void getQuery(Env env) throws Exception {
        Map<String, Object> body = env.get("{ httpEcho(value: \"hello\") }", null, null);
        expect("hello", data(body).get("httpEcho"), body);
    }

    private static void getWithVariablesAndOperationName(Env env) throws Exception {
        Map<String, Object> body = env.get("query First($v: String!) { httpEcho(value: $v) } query Second { httpEcho(value: \"two\") }",
                "{\"v\":\"one\"}", "First");
        expect("one", data(body).get("httpEcho"), body);
        body = env.get("query First($v: String!) { httpEcho(value: $v) } query Second { httpEcho(value: \"two\") }",
                "{\"v\":\"one\"}", "Second");
        expect("two", data(body).get("httpEcho"), body);
    }

    // graphql.path moves the endpoint: GET and POST work on the configured path, and the default path is not served.
    private static void configuredPath(Env env, String base) throws Exception {
        Map<String, Object> get = env.get("{ httpEcho(value: \"get\") }", null, null);
        expect("get", data(get).get("httpEcho"), get);
        expect("alpha", data(env.post("{ tenant }", "alpha")).get("tenant"), "a POST on the configured path");
        HttpResponse<String> old = env.client.send(HttpRequest.newBuilder(URI.create(base + "/graphql"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"{ tenant }\"}")).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        expect(404, old.statusCode(), "the default path after graphql.path moved the endpoint: " + old.body());
    }

    // A header of the request reaches the resolvers of that request only; a request without the header sees nothing.
    private static void contextPerRequest(Env env) throws Exception {
        expect("alpha", data(env.post("{ tenant tenantLoaded }", "alpha")).get("tenant"), "the first request");
        Map<String, Object> second = env.post("{ tenant tenantLoaded }", "beta");
        expect("beta", data(second).get("tenant"), second);
        expect("loaded-beta", data(second).get("tenantLoaded"), second);
        expect(null, data(env.post("{ tenant }", null)).get("tenant"), "a request without the header");
    }

    // THREADS clients send ROUNDS requests each, every request with a tenant of its own, at the same time. A response that
    // shows another tenant, a loader value of another tenant or the loader of another execution fails the check.
    private static void concurrentRequestsAreIsolated(Env env) throws Exception {
        Set<Object> loaderIds = Collections.synchronizedSet(new HashSet<>());
        List<String> failures = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int thread = 0; thread < THREADS; thread++) {
                int id = thread;
                futures.add(pool.submit(() -> {
                    for (int round = 0; round < ROUNDS; round++) {
                        String tenant = "t" + id + "-" + round;
                        try {
                            Map<String, Object> data = data(env.post("{ tenant tenantLoaded loaderId }", tenant));
                            if (!tenant.equals(data.get("tenant"))) {
                                failures.add(tenant + ": saw tenant " + data.get("tenant"));
                            }
                            if (!("loaded-" + tenant).equals(data.get("tenantLoaded"))) {
                                failures.add(tenant + ": loaded " + data.get("tenantLoaded"));
                            }
                            loaderIds.add(data.get("loaderId"));
                        } catch (IOException | RuntimeException | AssertionError e) {
                            failures.add(tenant + ": " + e);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get(SECONDS, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " of " + THREADS * ROUNDS + " requests saw another request's data: "
                    + failures.subList(0, Math.min(5, failures.size())));
        }
        expect(THREADS * ROUNDS, loaderIds.size(), "distinct data loaders, one for each execution");
    }

    private static final String GRAPHQL_RESPONSE_JSON = "application/graphql-response+json";
    private static final String JSON = "application/json";
    private static final String QUERY = "{ httpEcho(value: \"hello\") }";
    private static final String PARSE_ERROR = "{ httpEcho(value: ";
    private static final String VALIDATION_ERROR = "{ doesNotExist }";
    private static final String VARIABLE_ERROR = "query($v: String!) { httpEcho(value: $v) }";

    // Accept chooses the media type of a GET and of a POST: the higher q-value wins, an absent header and */* give application/json.
    private static void mediaTypeNegotiation(Env env) throws Exception {
        String[][] matrix = {
            {null, JSON},
            {"*/*", JSON},
            {JSON, JSON},
            {GRAPHQL_RESPONSE_JSON, GRAPHQL_RESPONSE_JSON},
            {"APPLICATION/GRAPHQL-RESPONSE+JSON", GRAPHQL_RESPONSE_JSON},
            {GRAPHQL_RESPONSE_JSON + ", " + JSON + ";q=0.9", GRAPHQL_RESPONSE_JSON},
            {JSON + ", " + GRAPHQL_RESPONSE_JSON + ";q=0.5", JSON},
            {GRAPHQL_RESPONSE_JSON + ";q=0.5, " + JSON, JSON},
            {GRAPHQL_RESPONSE_JSON + ", */*", GRAPHQL_RESPONSE_JSON},
            {"text/html, " + GRAPHQL_RESPONSE_JSON + ";q=0.1", GRAPHQL_RESPONSE_JSON},
        };
        for (String[] row : matrix) {
            for (String method : new String[] {"GET", "POST"}) {
                Reply reply = env.send(method, row[0], QUERY);
                String what = method + " with Accept <" + row[0] + ">: " + reply;
                expect(200, reply.status(), what);
                expect(row[1], reply.mediaType(), what);
                expect("hello", data(reply.body(env)).get("httpEcho"), what);
            }
        }
        for (String method : new String[] {"GET", "POST"}) {
            Reply reply = env.send(method, "application/xml", QUERY);
            expect(406, reply.status(), method + " with an Accept that lists neither type: " + reply);
        }
    }

    // Under application/graphql-response+json a request that fails before the execution answers 400 and one that executes answers
    // 200. Under application/json, or without Accept, the status stays 200.
    private static void requestErrorsStatus(Env env) throws Exception {
        String[][] failing = {{"a parse error", PARSE_ERROR}, {"a validation error", VALIDATION_ERROR},
            {"a variable coercion error", VARIABLE_ERROR}};
        for (String method : new String[] {"GET", "POST"}) {
            for (String[] failure : failing) {
                Reply reply = env.send(method, GRAPHQL_RESPONSE_JSON, failure[1]);
                String what = method + " with " + failure[0] + " under " + GRAPHQL_RESPONSE_JSON + ": " + reply;
                expect(400, reply.status(), what);
                expect(GRAPHQL_RESPONSE_JSON, reply.mediaType(), what);
                Map<String, Object> body = reply.body(env);
                expect(false, body.containsKey("data"), what);
                expect(true, body.get("errors") instanceof List<?> errors && !errors.isEmpty(), what);
                for (String accept : new String[] {JSON, null, "*/*"}) {
                    reply = env.send(method, accept, failure[1]);
                    what = method + " with " + failure[0] + " and Accept <" + accept + ">: " + reply;
                    expect(200, reply.status(), what);
                    expect(JSON, reply.mediaType(), what);
                    expect(true, reply.body(env).get("errors") instanceof List<?>, what);
                }
            }
            Reply reply = env.send(method, GRAPHQL_RESPONSE_JSON, QUERY);
            expect(200, reply.status(), method + " that executes under " + GRAPHQL_RESPONSE_JSON + ": " + reply);
        }
    }

    // The multipart route of the upload module answers the same media types and statuses as the endpoint of the library.
    private static void multipartMediaType(Env env) throws Exception {
        for (String accept : new String[] {null, JSON, GRAPHQL_RESPONSE_JSON}) {
            String expectedType = GRAPHQL_RESPONSE_JSON.equals(accept) ? GRAPHQL_RESPONSE_JSON : JSON;
            Reply ok = env.multipart(accept, QUERY, true);
            expect(200, ok.status(), "a multipart request with Accept <" + accept + ">: " + ok);
            expect(expectedType, ok.mediaType(), ok);
            expect("hello", data(ok.body(env)).get("httpEcho"), ok);
            Reply invalid = env.multipart(accept, QUERY, false);
            expect(400, invalid.status(), "an invalid multipart request with Accept <" + accept + ">: " + invalid);
            expect(expectedType, invalid.mediaType(), invalid);
            Reply failing = env.multipart(accept, VALIDATION_ERROR, true);
            expect(GRAPHQL_RESPONSE_JSON.equals(accept) ? 400 : 200, failing.status(),
                    "a multipart request that fails validation with Accept <" + accept + ">: " + failing);
            expect(expectedType, failing.mediaType(), failing);
        }
        Reply refused = env.multipart("application/xml", QUERY, true);
        expect(406, refused.status(), "a multipart request with an Accept that lists neither type: " + refused);
    }

    // A mutation does not run over GET: the answer is 405 with Allow: POST under both media types, and no resolver ran. A query works
    // over GET, a mutation works over POST, and the operation name decides which operation of a document counts.
    private static void getMutationMethodNotAllowed(Env env) throws Exception {
        String mutation = "mutation { httpMutate(value: \"changed\") }";
        String count = "{ httpMutationCount }";
        for (String accept : new String[] {null, JSON, GRAPHQL_RESPONSE_JSON}) {
            String expectedType = GRAPHQL_RESPONSE_JSON.equals(accept) ? GRAPHQL_RESPONSE_JSON : JSON;
            Reply refused = env.send("GET", accept, mutation);
            String what = "GET of a mutation with Accept <" + accept + ">: " + refused;
            expect(405, refused.status(), what);
            expect("POST", refused.allow(), what);
            expect(expectedType, refused.mediaType(), what);
            expect(true, refused.body(env).get("errors") instanceof List<?> errors && !errors.isEmpty(), what);
            expect(false, refused.body(env).containsKey("data"), what);
            Reply query = env.send("GET", accept, count);
            expect(200, query.status(), "GET of a query with Accept <" + accept + ">: " + query);
            expect(0, data(query.body(env)).get("httpMutationCount"), "no resolver ran for the refused GET: " + query);
        }
        String document = "query Read { httpEcho(value: \"read\") } mutation Write { httpMutate(value: \"written\") }";
        Reply read = env.send("GET", null, document, "Read");
        expect(200, read.status(), "GET that selects the query of a document with a mutation: " + read);
        expect("read", data(read.body(env)).get("httpEcho"), read);
        Reply write = env.send("GET", null, document, "Write");
        expect(405, write.status(), "GET that selects the mutation of a document: " + write);
        expect("POST", write.allow(), write);
        for (String accept : new String[] {null, JSON, GRAPHQL_RESPONSE_JSON}) {
            Reply done = env.send("POST", accept, mutation);
            expect(200, done.status(), "POST of a mutation with Accept <" + accept + ">: " + done);
            expect("changed", data(done.body(env)).get("httpMutate"), done);
        }
        expect(3, data(env.send("GET", null, count).body(env)).get("httpMutationCount"), "the three POST mutations ran and no GET did");
    }

    // micronaut.graphql.tools.http.get.enabled=false: every GET at the path is refused before anything of it runs, with a query or without one,
    // under both media types (a HEAD request too), with the body of the refusal of a mutation over GET; POST still serves queries and mutations, and the
    // WebSocket endpoint is not affected.
    private static void getDisabled(Env env, String authority) throws Exception {
        String query = "{ httpMutationCount }";
        for (String accept : new String[] {null, JSON, GRAPHQL_RESPONSE_JSON}) {
            refusesGetAndHead(env, accept, query);
            // The trailing slash names the same route for the router, so it is refused too.
            refusesGetAndHead(env.at(env.url() + "/"), accept, query);
            Reply read = env.send("POST", accept, query);
            expect(200, read.status(), "POST of a query with Accept <" + accept + ">: " + read);
            expect(0, data(read.body(env)).get("httpMutationCount"), read);
        }
        Reply write = env.send("POST", null, "mutation { httpMutate(value: \"changed\") }");
        expect(200, write.status(), "POST of a mutation: " + write);
        expect(1, data(env.send("POST", null, query).body(env)).get("httpMutationCount"), "the POST mutation ran and no GET did");
        // The refusal belongs to the route: a sibling path is not the route and answers as without the switch.
        for (String sibling : new String[] {env.url() + "/other", env.url() + "x"}) {
            Reply other = env.at(sibling).send("GET", null, query);
            expect(404, other.status(), "a GET of the sibling path " + sibling + ": " + other);
        }
        Frames frames = new Frames();
        WebSocket socket = env.client().newWebSocketBuilder().subprotocols("graphql-transport-ws")
                .buildAsync(URI.create("ws://" + authority + "/graphql-ws"), frames).get(SECONDS, TimeUnit.SECONDS);
        try {
            socket.sendText("{\"type\":\"connection_init\"}", true).get(SECONDS, TimeUnit.SECONDS);
            expect(true, frames.queue.poll(SECONDS, TimeUnit.SECONDS) instanceof String frame && frame.contains("connection_ack"),
                    "the WebSocket endpoint acknowledges the connection");
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done");
        }
    }

    // graphql.path names the same route with or without its slashes, so the switch holds for every spelling of it.
    private static void getDisabledSpelledPath(Env env) throws Exception {
        String query = "{ httpMutationCount }";
        for (String accept : new String[] {null, JSON, GRAPHQL_RESPONSE_JSON}) {
            refusesGetAndHead(env, accept, query);
            refusesGetAndHead(env.at(env.url() + "/"), accept, query);
        }
        Reply read = env.send("POST", null, query);
        expect(200, read.status(), "POST of a query: " + read);
        expect(0, data(read.body(env)).get("httpMutationCount"), read);
    }

    // The refusal follows graphql.path: the moved route refuses GET (with or without the trailing slash) and HEAD, the default path is
    // not the route and answers 404 as without the switch, and POST still serves.
    private static void getDisabledConfiguredPath(Env env, String base) throws Exception {
        String query = "{ httpMutationCount }";
        for (String accept : new String[] {null, JSON, GRAPHQL_RESPONSE_JSON}) {
            refusesGetAndHead(env, accept, query);
            refusesGetAndHead(env.at(env.url() + "/"), accept, query);
        }
        Reply old = env.at(base + "/graphql").send("GET", null, query);
        expect(404, old.status(), "a GET of the default path after graphql.path moved the endpoint: " + old);
        Reply read = env.send("POST", null, query);
        expect(200, read.status(), "POST of a query: " + read);
        expect(0, data(read.body(env)).get("httpMutationCount"), read);
    }

    // A GET with a query and without one is refused with the body of the refusal of a mutation over GET, which has no data, so no
    // resolver ran; a HEAD request has no body, so its status and Allow header are the evidence.
    private static void refusesGetAndHead(Env env, String accept, String query) throws Exception {
        String expectedType = GRAPHQL_RESPONSE_JSON.equals(accept) ? GRAPHQL_RESPONSE_JSON : JSON;
        for (Reply refused : List.of(env.send("GET", accept, query), env.send("GET", accept, null))) {
            String what = "a GET of " + env.url() + " with Accept <" + accept + ">: " + refused;
            expect(405, refused.status(), what);
            expect("POST", refused.allow(), what);
            expect(expectedType, refused.mediaType(), what);
            Map<String, Object> body = refused.body(env);
            expect(false, body.containsKey("data"), what);
            expect(true, body.get("errors") instanceof List<?> errors && errors.size() == 1
                    && errors.get(0) instanceof Map<?, ?> error && error.get("message") instanceof String
                    && error.get("extensions") instanceof Map<?, ?> extensions && "METHOD_NOT_ALLOWED".equals(extensions.get("code")), what);
        }
        // A HEAD request runs the GET route, so it is refused as well.
        Reply head = env.send("HEAD", accept, query);
        expect(405, head.status(), "a HEAD of " + env.url() + " with Accept <" + accept + ">: " + head);
        expect("POST", head.allow(), head);
    }

    // An operation that times out has no data. By default it answers 200 under every media type, with data of null; with
    // http.execution-timeout-status it answers that status, with no data entry, under every media type. An operation that
    // finishes keeps 200, and a request error keeps its own status.
    private static void operationFailureStatus(Env env, boolean configured) throws Exception {
        String stalled = "{ protectedStalled }";
        // the multipart route of the upload module has a controller of its own and answers the same
        for (String accept : new String[] {null, JSON, GRAPHQL_RESPONSE_JSON}) {
            String expectedType = GRAPHQL_RESPONSE_JSON.equals(accept) ? GRAPHQL_RESPONSE_JSON : JSON;
            Reply reply = env.multipart(accept, stalled, true);
            String what = "multipart of an operation that times out, Accept <" + accept + ">, status configured " + configured + ": " + reply;
            expect(configured ? 504 : 200, reply.status(), what);
            expect(expectedType, reply.mediaType(), what);
            Map<String, Object> body = reply.body(env);
            // the serializer of the multipart route leaves out a null, so the default response is only asserted to have no data
            expect(false, configured && body.containsKey("data"), what);
            expect(null, body.get("data"), what);
            expect(true, body.get("errors") instanceof List<?> errors && errors.size() == 1
                    && errors.get(0) instanceof Map<?, ?> error && error.get("extensions") instanceof Map<?, ?> extensions
                    && "EXECUTION_TIMEOUT".equals(extensions.get("code")), what);
        }
        for (String method : new String[] {"GET", "POST"}) {
            for (String accept : new String[] {null, JSON, GRAPHQL_RESPONSE_JSON}) {
                String expectedType = GRAPHQL_RESPONSE_JSON.equals(accept) ? GRAPHQL_RESPONSE_JSON : JSON;
                Reply reply = env.send(method, accept, stalled);
                String what = method + " of an operation that times out, Accept <" + accept + ">, status configured " + configured + ": " + reply;
                expect(configured ? 504 : 200, reply.status(), what);
                expect(expectedType, reply.mediaType(), what);
                Map<String, Object> body = reply.body(env);
                expect(configured, !body.containsKey("data"), what);
                if (!configured) {
                    expect(null, body.get("data"), what);
                }
                expect(true, body.get("errors") instanceof List<?> errors && errors.size() == 1
                        && errors.get(0) instanceof Map<?, ?> error && error.get("extensions") instanceof Map<?, ?> extensions
                        && "EXECUTION_TIMEOUT".equals(extensions.get("code")), what);
            }
            Reply finished = env.send(method, GRAPHQL_RESPONSE_JSON, "{ protectedChain { name next { name } } }");
            expect(200, finished.status(), method + " of an operation that finishes: " + finished);
            expect(true, finished.body(env).get("data") instanceof Map<?, ?>, finished);
            Reply invalid = env.send(method, GRAPHQL_RESPONSE_JSON, VALIDATION_ERROR);
            expect(400, invalid.status(), method + " of a request error under " + GRAPHQL_RESPONSE_JSON + ": " + invalid);
            Reply invalidJson = env.send(method, JSON, VALIDATION_ERROR);
            expect(200, invalidJson.status(), method + " of a request error under " + JSON + ": " + invalidJson);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> data(Map<String, Object> body) {
        Object data = body.get("data");
        if (!(data instanceof Map<?, ?>)) {
            throw new AssertionError("no data in the response: " + body);
        }
        return (Map<String, Object>) data;
    }

    private static void expect(Object expected, Object actual, Object context) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("expected <" + expected + "> but was <" + actual + ">: " + context);
        }
    }

    private record Env(HttpClient client, JsonMapper json, String url) {

        Env at(String other) {
            return new Env(client, json, other);
        }

        Map<String, Object> get(String query, String variables, String operationName) throws IOException, InterruptedException {
            StringBuilder uri = new StringBuilder(url).append("?query=").append(encode(query));
            if (variables != null) {
                uri.append("&variables=").append(encode(variables));
            }
            if (operationName != null) {
                uri.append("&operationName=").append(encode(operationName));
            }
            return send(HttpRequest.newBuilder(URI.create(uri.toString())).header("Accept", "application/json").GET().build());
        }

        Map<String, Object> post(String query, String tenant) throws IOException, InterruptedException {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("query", query))));
            if (tenant != null) {
                request.header("X-Tenant", tenant);
            }
            return send(request.build());
        }

        Reply send(String method, String accept, String query) throws IOException, InterruptedException {
            return send(method, accept, query, null);
        }

        Reply send(String method, String accept, String query, String operationName) throws IOException, InterruptedException {
            HttpRequest.Builder request;
            if ("GET".equals(method) || "HEAD".equals(method)) {
                request = HttpRequest.newBuilder(URI.create(query == null ? url : url + "?query=" + encode(query)
                        + (operationName == null ? "" : "&operationName=" + encode(operationName))))
                        .method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                Map<String, Object> payload = operationName == null ? Map.of("query", query) : Map.of("query", query, "operationName", operationName);
                request = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)));
            }
            if (accept != null) {
                request.header("Accept", accept);
            }
            return reply(request.build());
        }

        Reply multipart(String accept, String query, boolean withMap) throws IOException, InterruptedException {
            String boundary = "tck-boundary";
            StringBuilder body = new StringBuilder();
            body.append("--").append(boundary).append("\r\nContent-Disposition: form-data; name=\"operations\"\r\n\r\n")
                    .append(json.writeValueAsString(Map.of("query", query))).append("\r\n");
            if (withMap) {
                body.append("--").append(boundary).append("\r\nContent-Disposition: form-data; name=\"map\"\r\n\r\n{}\r\n");
            }
            body.append("--").append(boundary).append("--\r\n");
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
            if (accept != null) {
                request.header("Accept", accept);
            }
            return reply(request.build());
        }

        private Reply reply(HttpRequest request) throws IOException, InterruptedException {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            int parameters = contentType.indexOf(';');
            return new Reply(response.statusCode(), parameters < 0 ? contentType : contentType.substring(0, parameters),
                    response.headers().firstValue("Allow").orElse(null), response.body());
        }

        private Map<String, Object> send(HttpRequest request) throws IOException, InterruptedException {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new AssertionError("HTTP status " + response.statusCode() + ", expected 200: " + response.body());
            }
            return json.readValue(response.body(), OBJECT);
        }

        private static String encode(String value) {
            return URLEncoder.encode(value, StandardCharsets.UTF_8);
        }
    }

    private static final class Frames implements WebSocket.Listener {

        private final BlockingQueue<String> queue = new LinkedBlockingQueue<>();

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            queue.add(data.toString());
            webSocket.request(1);
            return null;
        }
    }

    private record Reply(int status, String mediaType, String allow, String text) {

        Map<String, Object> body(Env env) throws IOException {
            return env.json().readValue(text, OBJECT);
        }

        @Override
        public String toString() {
            return "status " + status + ", content type <" + mediaType + ">, body " + text;
        }
    }
}
