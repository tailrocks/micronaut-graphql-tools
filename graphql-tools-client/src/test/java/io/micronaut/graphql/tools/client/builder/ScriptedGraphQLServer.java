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
package io.micronaut.graphql.tools.client.builder;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * A GraphQL endpoint for the specs of the builder settings: it records the headers of each request and answers by the
 * {@code X-Kind} header of the request, so that a spec picks the kind of answer for each call.
 *
 * <ul>
 *   <li>{@code ok}: 200 with data;</li>
 *   <li>{@code errors}: 200 with a GraphQL error;</li>
 *   <li>{@code unavailable}: 503 with a GraphQL error body and {@code Retry-After};</li>
 *   <li>{@code rejected}: 400 with a GraphQL error body and {@code Retry-After};</li>
 *   <li>{@code bad-gateway}: 502 with a plain text body and {@code Retry-After};</li>
 *   <li>{@code slow}: data after a delay that a client with a short timeout does not wait for.</li>
 * </ul>
 *
 * Every answer carries {@code X-Server-Token}, whatever its status, and a {@code Set-Cookie} header for each {@code X-Set-Cookie}
 * header of the request, so that a spec makes the server set cookies.
 */
public final class ScriptedGraphQLServer implements AutoCloseable {

    private final HttpServer server;
    private final List<Map<String, List<String>>> requests = new CopyOnWriteArrayList<>();

    public ScriptedGraphQLServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/graphql", this::answer);
        server.start();
    }

    /**
     * @return the URL of the server, without a path
     */
    public String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /**
     * @return the headers of each request so far, by lower-case name
     */
    public List<Map<String, List<String>>> requests() {
        return requests;
    }

    /**
     * @return the headers of the last request, by lower-case name
     */
    public Map<String, List<String>> last() {
        return requests.get(requests.size() - 1);
    }

    private void answer(HttpExchange exchange) throws IOException {
        Map<String, List<String>> seen = new TreeMap<>();
        exchange.getRequestHeaders().forEach((name, values) -> seen.put(name.toLowerCase(Locale.ROOT), new ArrayList<>(values)));
        requests.add(seen);
        String kind = exchange.getRequestHeaders().getFirst("X-Kind");
        int status = 200;
        String body = "{\"data\":{\"a\":1}}";
        String type = "application/json";
        switch (kind == null ? "ok" : kind) {
            case "errors" -> body = "{\"errors\":[{\"message\":\"boom\"}]}";
            case "unavailable" -> {
                status = 503;
                body = "{\"errors\":[{\"message\":\"overloaded\"}]}";
                exchange.getResponseHeaders().add("Retry-After", "7");
            }
            case "rejected" -> {
                status = 400;
                body = "{\"errors\":[{\"message\":\"rejected\"}]}";
                exchange.getResponseHeaders().add("Retry-After", "9");
            }
            case "bad-gateway" -> {
                status = 502;
                body = "Bad Gateway";
                type = "text/plain";
                exchange.getResponseHeaders().add("Retry-After", "11");
            }
            case "slow" -> sleep(2_000);
            default -> { }
        }
        byte[] answer = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", type);
        exchange.getResponseHeaders().add("X-Server-Token", "token-" + status);
        List<String> setCookies = exchange.getRequestHeaders().get("X-Set-Cookie");
        if (setCookies != null) {
            setCookies.forEach(cookie -> exchange.getResponseHeaders().add("Set-Cookie", cookie));
        }
        exchange.sendResponseHeaders(status, answer.length);
        exchange.getResponseBody().write(answer);
        exchange.close();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        server.stop(0);
        ((java.util.concurrent.ExecutorService) server.getExecutor()).shutdownNow();
    }
}
