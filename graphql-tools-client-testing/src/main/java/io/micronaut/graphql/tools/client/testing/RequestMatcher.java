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

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Decides whether a rule of the stub server answers a request. A matcher runs while the server holds its lock, so it must be quick,
 * pure and must not block. A matcher that throws, on a request of a shape that it did not expect, makes the server answer that request
 * with a {@code 500} that starts with {@code the matcher failed}; the request is recorded.
 */
@Experimental
@FunctionalInterface
public interface RequestMatcher {

    /**
     * Tells whether this matcher accepts the request.
     *
     * @param request the recorded request
     * @return {@code true} to let the rule answer
     */
    boolean matches(RecordedRequest request);

    /**
     * A matcher that accepts the requests that both this matcher and {@code other} accept.
     *
     * @param other the other matcher
     * @return the combined matcher
     */
    default RequestMatcher and(RequestMatcher other) {
        Objects.requireNonNull(other, "other");
        return request -> matches(request) && other.matches(request);
    }

    /**
     * A matcher that accepts the requests that this matcher or {@code other} accepts.
     *
     * @param other the other matcher
     * @return the combined matcher
     */
    default RequestMatcher or(RequestMatcher other) {
        Objects.requireNonNull(other, "other");
        return request -> matches(request) || other.matches(request);
    }

    /**
     * A matcher that accepts every request.
     *
     * @return the matcher
     */
    static RequestMatcher any() {
        return request -> true;
    }

    /**
     * A matcher that accepts what {@code matcher} rejects.
     *
     * @param matcher the matcher to negate
     * @return the matcher
     */
    static RequestMatcher not(RequestMatcher matcher) {
        Objects.requireNonNull(matcher, "matcher");
        return request -> !matcher.matches(request);
    }

    /**
     * A matcher on the {@code operationName} of the request body.
     *
     * @param operationName the operation name
     * @return the matcher
     */
    static RequestMatcher operation(String operationName) {
        Objects.requireNonNull(operationName, "operationName");
        return request -> operationName.equals(request.operationName());
    }

    /**
     * A matcher on the exact path of the request, without the query string.
     *
     * @param exactPath the path
     * @return the matcher
     */
    static RequestMatcher path(String exactPath) {
        Objects.requireNonNull(exactPath, "exactPath");
        return request -> exactPath.equals(request.path());
    }

    /**
     * A matcher on the HTTP method, ignoring case.
     *
     * @param method the method, such as {@code POST}
     * @return the matcher
     */
    static RequestMatcher method(String method) {
        Objects.requireNonNull(method, "method");
        return request -> method.equalsIgnoreCase(request.method());
    }

    /**
     * A matcher that accepts a request with a header of this name (ignoring case) that has this value.
     *
     * @param name  the header name
     * @param value the header value
     * @return the matcher
     */
    static RequestMatcher header(String name, String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        String lowerCaseName = name.toLowerCase(Locale.ROOT);
        return request -> request.headers().getOrDefault(lowerCaseName, List.of()).contains(value);
    }

    /**
     * A matcher on the {@code variables} of the request body. It uses the same comparison as the wire assertions of
     * {@link WireAssertions}: the order of the members of an object does not matter, and numbers are compared by numeric value, so
     * {@code 1} and {@code 1.0} are equal, an int and a long of the same value are equal, and an integer of any size is exact. The
     * request side is the {@link RecordedRequest#variables()} that the server parsed with its own mapper. The expected text is parsed
     * once, here, with the default mapper that Micronaut finds on the class path, not with a mapper that the builder was given, because
     * a matcher has no server yet. The comparison is by value, so the two mappers do not matter for the result, but the default mapper
     * must exist: without a JSON implementation on the class path this method throws {@link IllegalStateException}.
     *
     * @param expectedJson the expected variables, as JSON text
     * @return the matcher
     * @throws IllegalArgumentException when the text is not valid JSON
     * @throws IllegalStateException when no JSON implementation is on the class path
     */
    static RequestMatcher variables(String expectedJson) {
        JsonNode expected = JsonText.parseOrThrow(JsonText.defaultMapper(), expectedJson, "the expected text");
        return request -> JsonDiff.differences("$.variables", expected, request.variables()).isEmpty();
    }
}
