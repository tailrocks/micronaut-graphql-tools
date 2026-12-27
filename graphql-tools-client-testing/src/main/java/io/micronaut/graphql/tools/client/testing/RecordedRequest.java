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

import io.micronaut.core.annotation.Experimental;
import io.micronaut.json.tree.JsonNode;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * A request as the stub server received it, recorded when it arrived and before it was answered.
 *
 * <p>The body is kept twice: {@code bodyBytes} are the bytes as they arrived, and {@code body} is their text view, decoded as UTF-8
 * with U+FFFD for each byte sequence that is not valid UTF-8. Read {@code bodyBytes} for a body that is not text.</p>
 *
 * <p>{@code bodyJson} is the whole body as a tree: an object, a batch array or any other JSON value. It is {@code null} when the body is
 * not JSON (a multipart upload, an empty body, malformed text, or text after the first JSON value such as a second value), and the body
 * is always kept. Use it to compare the whole body, so that a member that the client sent in addition to the four below is seen.</p>
 *
 * <p>The four parsed members are {@code null} when the body is not a JSON object (a multipart upload, a batch array or malformed
 * text). {@code variables} tells an absent member ({@code null}) from an explicit JSON {@code null} (a {@link JsonNode} for which
 * {@code isNull()} is true) and from an object.</p>
 *
 * @param sequence      the arrival order since the last reset, from 0
 * @param method        the HTTP method
 * @param path          the raw path, as sent: not decoded and without the query string
 * @param rawQuery      the raw query string without the {@code ?}, or {@code null}
 * @param headers       the headers by lower-case name, in arrival order, immutable
 * @param cookies       the cookies of the {@code Cookie} header lines, values as sent
 * @param body          the body decoded as UTF-8
 * @param bodyBytes     the body bytes as received; the accessor returns a copy
 * @param bodyJson      the whole body parsed as JSON, or {@code null} when the body is not JSON
 * @param operationName the {@code operationName} of the body, or {@code null}
 * @param query         the {@code query} of the body, or {@code null}
 * @param variables     the {@code variables} of the body, or {@code null}
 * @param extensions    the {@code extensions} of the body, or {@code null}
 */
@Experimental
public record RecordedRequest(
        int sequence,
        String method,
        String path,
        @Nullable String rawQuery,
        Map<String, List<String>> headers,
        List<Cookie> cookies,
        String body,
        byte[] bodyBytes,
        @Nullable JsonNode bodyJson,
        @Nullable String operationName,
        @Nullable String query,
        @Nullable JsonNode variables,
        @Nullable JsonNode extensions) {

    // takes immutable copies of the headers, the cookies and the body bytes
    public RecordedRequest {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        headers = Collections.unmodifiableMap(copy);
        cookies = List.copyOf(cookies);
        bodyBytes = bodyBytes.clone();
    }

    /**
     * Returns the first value of a header.
     *
     * @param name the header name, in any case
     * @return the value, or {@code null} when the request has no such header
     */
    public @Nullable String header(String name) {
        List<String> values = headers.get(name.toLowerCase(Locale.ROOT));
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    /**
     * Returns all values of a header, one for each line.
     *
     * @param name the header name, in any case
     * @return the values, empty when the request has no such header
     */
    public List<String> headers(String name) {
        return headers.getOrDefault(name.toLowerCase(Locale.ROOT), List.of());
    }

    /**
     * Returns the value of the first cookie with this name.
     *
     * @param name the cookie name, case-sensitive
     * @return the value, or {@code null} when the request has no such cookie
     */
    public @Nullable String cookie(String name) {
        for (Cookie cookie : cookies) {
            if (cookie.name().equals(name)) {
                return cookie.value();
            }
        }
        return null;
    }

    /**
     * Returns the body bytes as the server received them, also when they are not text.
     *
     * @return a copy of the bytes
     */
    @Override
    public byte[] bodyBytes() {
        return bodyBytes.clone();
    }

    /**
     * Compares all components, the body bytes by content: two requests with equal bytes in separate arrays are equal.
     *
     * @param other the other object
     * @return {@code true} when it is a request with equal components
     */
    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof RecordedRequest that
                && sequence == that.sequence
                && method.equals(that.method)
                && path.equals(that.path)
                && Objects.equals(rawQuery, that.rawQuery)
                && headers.equals(that.headers)
                && cookies.equals(that.cookies)
                && body.equals(that.body)
                && Arrays.equals(bodyBytes, that.bodyBytes)
                && Objects.equals(bodyJson, that.bodyJson)
                && Objects.equals(operationName, that.operationName)
                && Objects.equals(query, that.query)
                && Objects.equals(variables, that.variables)
                && Objects.equals(extensions, that.extensions);
    }

    /**
     * Hashes all components, the body bytes by content, as {@link #equals(Object)} compares them.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(sequence, method, path, rawQuery, headers, cookies, body, Arrays.hashCode(bodyBytes), bodyJson, operationName,
                query, variables, extensions);
    }

    /**
     * Lists the components as a record does, with the body bytes as a length, such as {@code bodyBytes=[12 bytes]}. The parsed tree is left
     * out: it is the text of {@code body}.
     *
     * @return the text
     */
    @Override
    public String toString() {
        return "RecordedRequest[sequence=" + sequence + ", method=" + method + ", path=" + path + ", rawQuery=" + rawQuery
                + ", headers=" + headers + ", cookies=" + cookies + ", body=" + body + ", bodyBytes=[" + bodyBytes.length + " bytes]"
                + ", operationName=" + operationName + ", query=" + query + ", variables=" + variables + ", extensions=" + extensions + "]";
    }

    /**
     * A cookie of the {@code Cookie} header.
     *
     * @param name  the name
     * @param value the value as sent, with its quotes if it had some
     */
    public record Cookie(String name, String value) {
    }
}
