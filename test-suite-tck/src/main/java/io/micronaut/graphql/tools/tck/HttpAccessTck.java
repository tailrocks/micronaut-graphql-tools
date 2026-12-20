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
import io.micronaut.json.JsonMapper;
import io.micronaut.runtime.server.EmbeddedServer;

import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static io.micronaut.graphql.tools.tck.Wire.expect;
import static io.micronaut.graphql.tools.tck.Wire.path;

/**
 * The end-to-end checks of the HTTP request and response in a resolver (the scenario {@code http-access}): a real client sets
 * request headers and reads response headers and cookies over HTTP, and sends headers on a WebSocket upgrade request; and the
 * request member {@code extensions}, which a real client sends in the body of a POST, in the query string of a GET and a POST and in the
 * payload of a WebSocket {@code subscribe} message, and which the fixture reads from the {@code ExecutionInput} (a value that is not a JSON
 * object is a {@code 400} over HTTP). Two further checks run the scenario {@code errors-customizer-request}: a real client names the
 * operation of a document of two and sends an {@code Accept-Language} header, over an HTTP POST and on the upgrade request of a
 * WebSocket connection, and the fixture's {@code GraphQLErrorsCustomizer} writes what it received (operation name, locale, transport)
 * into the error. A failed expectation is an {@link AssertionError} that names it.
 */
public final class HttpAccessTck {

    private static final String ERRORS_DOCUMENT = "query Stock { erBoom } query Other { erOther }";
    private static final String EXTENSIONS_QUERY = "{ haRequestExtensions }";
    private static final String EXTENSIONS = "{\"persistedQuery\":{\"version\":1,\"sha256Hash\":\"abc\"}}";
    // what the fixture writes for EXTENSIONS: the map of the ExecutionInput as text, keys of the top level sorted
    private static final String EXTENSIONS_TEXT = "{persistedQuery={version=1, sha256Hash=abc}}";

    private static final List<String> CHECKS = List.of(
            "response-cookie-and-header",
            "request-header-over-http",
            "request-header-over-websocket",
            "optional-response-over-websocket",
            "plain-response-over-websocket",
            "request-is-the-upgrade-request-over-websocket",
            "request-is-shared-by-the-operations-of-a-connection",
            "anonymous-principal-over-websocket",
            "mutation-parameters-over-websocket",
            "subscription-parameters-over-websocket",
            "request-extensions-in-post-body",
            "request-extensions-in-get-parameter",
            "request-extensions-in-post-parameter",
            "request-extensions-absent-or-empty",
            "request-extensions-not-an-object",
            "request-extensions-over-websocket",
            "errors-customizer-gets-the-request-over-http",
            "errors-customizer-gets-the-request-over-websocket");

    private HttpAccessTck() {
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
        try (ApplicationContext context = ApplicationContext.builder().properties(Tck.applicationProperties(check.startsWith("errors-customizer") ? "errors-customizer-request" : "http-access")).start();
             HttpClient client = HttpClient.newHttpClient()) {
            EmbeddedServer server = context.getBean(EmbeddedServer.class).start();
            JsonMapper json = context.getBean(JsonMapper.class);
            String authority = server.getHost() + ":" + server.getPort();
            Map<String, String> tck = Map.of("X-Tck", "hello");
            switch (check) {
                case "response-cookie-and-header" -> {
                    Wire.Reply reply = Wire.post(client, json, authority, Map.of(), "{ haSetCookie }");
                    expect(true, path(reply.body(), "data", "haSetCookie"), reply.body());
                    expect(List.of("set"), reply.headers().get("x-resolver"), reply.headers());
                    List<String> cookies = reply.headers().get("set-cookie");
                    if (cookies == null || cookies.stream().noneMatch(cookie -> cookie.startsWith("session=abc"))) {
                        throw new AssertionError("no cookie session=abc in " + reply.headers());
                    }
                }
                case "request-header-over-http" -> {
                    Wire.Reply reply = Wire.post(client, json, authority, tck, "{ haRequestHeader }");
                    expect("hello", path(reply.body(), "data", "haRequestHeader"), reply.body());
                }
                case "request-header-over-websocket" -> {
                    Map<String, Object> payload = Wire.websocket(client, json, authority, tck, "{ haRequestHeader }");
                    expect("hello", path(payload, "data", "haRequestHeader"), payload);
                }
                case "optional-response-over-websocket" -> {
                    Map<String, Object> payload = Wire.websocket(client, json, authority, tck, "{ haOptionalResponse }");
                    expect(false, path(payload, "data", "haOptionalResponse"), payload);
                }
                case "request-is-the-upgrade-request-over-websocket" -> {
                    Wire.Reply http = Wire.post(client, json, authority, Map.of(), "{ haRequestPath }");
                    expect("/graphql", path(http.body(), "data", "haRequestPath"), http.body());
                    Map<String, Object> payload = Wire.websocket(client, json, authority, tck, "{ haRequestPath }");
                    expect("/graphql-ws", path(payload, "data", "haRequestPath"), payload);
                }
                case "request-is-shared-by-the-operations-of-a-connection" -> {
                    String query = "{ haRequestIdentity }";
                    List<Map<String, Object>> same = Wire.websocket(client, json, authority, tck, List.of(query, query, query));
                    Object first = path(same.get(0), "data", "haRequestIdentity");
                    expect(first, path(same.get(1), "data", "haRequestIdentity"), same);
                    expect(first, path(same.get(2), "data", "haRequestIdentity"), same);
                }
                case "anonymous-principal-over-websocket" -> {
                    Map<String, Object> payload = Wire.websocket(client, json, authority, tck, "{ haPrincipal }");
                    expect("none", path(payload, "data", "haPrincipal"), payload);
                }
                case "mutation-parameters-over-websocket" -> {
                    Map<String, Object> payload = Wire.websocket(client, json, authority, tck,
                            "mutation { haMutationRequestHeader haMutationOptionalResponse }");
                    expect("hello", path(payload, "data", "haMutationRequestHeader"), payload);
                    expect(false, path(payload, "data", "haMutationOptionalResponse"), payload);
                    Map<String, Object> plain = Wire.websocket(client, json, authority, tck, "mutation { haMutationResponse }");
                    expect("HTTP_RESPONSE_UNAVAILABLE", path(plain, "errors", 0, "extensions", "code"), plain);
                }
                case "subscription-parameters-over-websocket" -> {
                    Map<String, Object> header = Wire.websocket(client, json, authority, tck, "subscription { haSubscriptionRequestHeader }");
                    expect("hello", path(header, "data", "haSubscriptionRequestHeader"), header);
                    Map<String, Object> optional = Wire.websocket(client, json, authority, tck,
                            "subscription { haSubscriptionOptionalResponse }");
                    expect(false, path(optional, "data", "haSubscriptionOptionalResponse"), optional);
                    Map<String, Object> plain = Wire.websocket(client, json, authority, tck, "subscription { haSubscriptionResponse }");
                    expect("HTTP_RESPONSE_UNAVAILABLE", path(plain, "errors", 0, "extensions", "code"), plain);
                }
                case "request-extensions-in-post-body" -> {
                    Wire.Reply reply = Wire.postText(client, authority, Map.of(), "{\"query\":\"" + EXTENSIONS_QUERY + "\",\"extensions\":" + EXTENSIONS + "}", json);
                    expect(200, reply.status(), reply.body());
                    expect(EXTENSIONS_TEXT, path(reply.body(), "data", "haRequestExtensions"), reply.body());
                }
                case "request-extensions-in-get-parameter" -> {
                    Wire.Reply reply = Wire.get(client, json, authority, "query=" + encode(EXTENSIONS_QUERY) + "&extensions=" + encode(EXTENSIONS));
                    expect(200, reply.status(), reply.body());
                    expect(EXTENSIONS_TEXT, path(reply.body(), "data", "haRequestExtensions"), reply.body());
                }
                case "request-extensions-in-post-parameter" -> {
                    Wire.Reply reply = Wire.postTo(client, json, authority, "?query=" + encode(EXTENSIONS_QUERY) + "&extensions=" + encode(EXTENSIONS));
                    expect(200, reply.status(), reply.body());
                    expect(EXTENSIONS_TEXT, path(reply.body(), "data", "haRequestExtensions"), reply.body());
                }
                case "request-extensions-absent-or-empty" -> {
                    String start = "{\"query\":\"" + EXTENSIONS_QUERY + "\"";
                    for (String body : new String[] {start + "}", start + ",\"extensions\":null}", start + ",\"extensions\":{}}"}) {
                        Wire.Reply reply = Wire.postText(client, authority, Map.of(), body, json);
                        expect(200, reply.status(), reply.body());
                        expect("{}", path(reply.body(), "data", "haRequestExtensions"), body + " -> " + reply.body());
                    }
                    Wire.Reply get = Wire.get(client, json, authority, "query=" + encode(EXTENSIONS_QUERY));
                    expect("{}", path(get.body(), "data", "haRequestExtensions"), get.body());
                }
                case "request-extensions-not-an-object" -> {
                    for (String value : new String[] {"\"text\"", "[1]", "5", "true"}) {
                        refused(Wire.postText(client, authority, Map.of(), "{\"query\":\"" + EXTENSIONS_QUERY + "\",\"extensions\":" + value + "}", json),
                                "body extensions " + value);
                        refused(Wire.get(client, json, authority, "query=" + encode(EXTENSIONS_QUERY) + "&extensions=" + encode(value)),
                                "parameter extensions " + value);
                    }
                    refused(Wire.get(client, json, authority, "query=" + encode(EXTENSIONS_QUERY) + "&extensions=" + encode("{x")), "parameter extensions {x");
                }
                case "request-extensions-over-websocket" -> {
                    Map<String, Object> payload = Wire.websocket(client, json, authority, Map.of(), List.of(EXTENSIONS_QUERY),
                            Map.of("extensions", json.readValue(EXTENSIONS, Wire.OBJECT))).get(0);
                    expect(EXTENSIONS_TEXT, path(payload, "data", "haRequestExtensions"), payload);
                    Map<String, Object> plain = Wire.websocket(client, json, authority, Map.of(), EXTENSIONS_QUERY);
                    expect("{}", path(plain, "data", "haRequestExtensions"), plain);
                    // a payload member that is not an object is ignored, as variables are: the operation runs with empty extensions
                    Map<String, Object> notAnObject = Wire.websocket(client, json, authority, Map.of(), List.of(EXTENSIONS_QUERY),
                            Map.of("extensions", List.of(1))).get(0);
                    expect("{}", path(notAnObject, "data", "haRequestExtensions"), notAnObject);
                }
                case "errors-customizer-gets-the-request-over-http" -> customizerSaw(
                        Wire.post(client, json, authority, Map.of("Accept-Language", "fr-CA"),
                                Map.of("query", ERRORS_DOCUMENT, "operationName", "Stock")).body(), "HTTP");
                case "errors-customizer-gets-the-request-over-websocket" -> customizerSaw(
                        Wire.websocket(client, json, authority, Map.of("Accept-Language", "fr-CA"), List.of(ERRORS_DOCUMENT),
                                Map.of("operationName", "Stock")).get(0), "WEBSOCKET");
                default -> {
                    Map<String, Object> payload = Wire.websocket(client, json, authority, tck, "{ haResponse haOptionalResponse }");
                    expect(1, ((List<?>) payload.get("errors")).size(), payload);
                    expect("HTTP_RESPONSE_UNAVAILABLE", path(payload, "errors", 0, "extensions", "code"), payload);
                    String message = String.valueOf(path(payload, "errors", 0, "message"));
                    if (!message.contains("Optional<MutableHttpResponse<?>>") || message.contains("NullPointerException")) {
                        throw new AssertionError("the message does not tell to declare the Optional form: " + message);
                    }
                    expect(false, path(payload, "data", "haOptionalResponse"), payload);
                }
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

    private static void customizerSaw(Map<String, Object> body, String transport) {
        expect("The operation Stock failed.", path(body, "errors", 0, "message"), body);
        expect(transport, path(body, "errors", 0, "extensions", "transport"), body);
        expect("fr-CA", path(body, "errors", 0, "extensions", "locale"), body);
    }

    private static void refused(Wire.Reply reply, String what) {
        expect(400, reply.status(), what + ": " + reply.body());
        expect(false, reply.body().containsKey("data"), what + ": " + reply.body());
        expect(true, reply.body().get("errors") instanceof List<?> errors && errors.size() == 1, what + ": " + reply.body());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
