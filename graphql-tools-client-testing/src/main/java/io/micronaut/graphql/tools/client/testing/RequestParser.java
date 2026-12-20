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
package io.micronaut.graphql.tools.client.testing;

import com.sun.net.httpserver.HttpExchange;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Turns an incoming exchange into a {@link RecordedRequest}: the wire fields, the cookies and the parsed GraphQL members. */
final class RequestParser {

    private RequestParser() {
    }

    // records the exchange under this sequence number
    static RecordedRequest record(int sequence, HttpExchange exchange, byte[] body, Operation operation) {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        exchange.getRequestHeaders().forEach((name, values) ->
                headers.computeIfAbsent(name.toLowerCase(Locale.ROOT), key -> new ArrayList<>()).addAll(values));
        String path = exchange.getRequestURI().getRawPath();
        return new RecordedRequest(sequence, exchange.getRequestMethod(), path != null ? path : "",
                exchange.getRequestURI().getRawQuery(), headers, cookies(headers.getOrDefault("cookie", List.of())),
                new String(body, StandardCharsets.UTF_8), body, operation.bodyJson(), operation.operationName(), operation.query(),
                operation.variables(), operation.extensions());
    }

    // splits the lines of the Cookie header into cookies; the value is everything after the first '=', as sent
    static List<RecordedRequest.Cookie> cookies(List<String> cookieHeaders) {
        List<RecordedRequest.Cookie> cookies = new ArrayList<>();
        for (String header : cookieHeaders) {
            for (String pair : header.split(";")) {
                String trimmed = pair.trim();
                int equals = trimmed.indexOf('=');
                if (equals > 0) {
                    cookies.add(new RecordedRequest.Cookie(trimmed.substring(0, equals).trim(), trimmed.substring(equals + 1).trim()));
                }
            }
        }
        return cookies;
    }

    /**
     * The JSON of a request body and the GraphQL members of it. Every member is {@code null} when absent or of another type than the
     * specification gives, and so is the tree when the body is not JSON.
     *
     * @param bodyJson      the whole body as a tree
     * @param operationName the operation name
     * @param query         the document
     * @param variables     the variables
     * @param extensions    the extensions
     */
    record Operation(@Nullable JsonNode bodyJson, @Nullable String operationName, @Nullable String query, @Nullable JsonNode variables,
                     @Nullable JsonNode extensions) {

        private static final Operation NONE = new Operation(null, null, null, null, null);

        // reads a body: any JSON gives a tree, and an object also gives its members; a body that is not JSON gives an operation without any
        static Operation parse(JsonMapper mapper, byte[] body) {
            if (body.length == 0) {
                return NONE;
            }
            JsonNode root = JsonText.parseOrNull(mapper, body);
            if (root == null) {
                return NONE;
            }
            if (!root.isObject()) {
                return new Operation(root, null, null, null, null);
            }
            return new Operation(root, text(root, "operationName"), text(root, "query"), root.get("variables"), root.get("extensions"));
        }

        private static @Nullable String text(JsonNode object, String member) {
            JsonNode value = object.get(member);
            return value != null && value.isString() ? value.getStringValue() : null;
        }
    }
}
