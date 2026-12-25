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
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * Assertions on what a client sent: the operation name, the variables, the extensions or the whole body of a request, compared with
 * expected JSON. The request is a {@link RecordedRequest} that the stub server recorded, or the request that an
 * {@link OperationDescriptor} encodes, so a test can pin the wire form of a generated operation without a server.
 *
 * <pre>{@code
 * WireAssertions.assertVariables(server.getOnlyRequest(), "{\"id\":\"1\"}");
 * WireAssertions.assertBody(operation, mapper, "{\"query\":\"...\",\"operationName\":\"GetOrder\",\"variables\":{\"id\":\"1\"}}");
 * }</pre>
 *
 * <p>The comparison is by value, so the order of the members of an object does not matter, and the order of the elements of an array
 * does. Numbers are compared by numeric value: {@code 1} and {@code 1.0} are equal, and so are an int and a long of the same value,
 * whatever the mapper reads them as. An integer of any size is exact ({@code 9007199254740993} is not {@code 9007199254740992}). A
 * fractional number is parsed as a double by the default mapper, so precision beyond a double is not checked. On a mismatch the method
 * throws an {@link AssertionError} that names each differing path, such as {@code $.variables.id}, says what was expected and what the
 * request had, and prints both JSON texts. A number in a message is written as the parsed node renders it, so {@code 1.50} appears as
 * {@code 1.5}. Paths are those of the whole body, also when only one member is compared. The assertions are plain methods and use no
 * assertion library.</p>
 *
 * <p>The expected JSON of a member assertion is text, and {@code null} stands for a member that must be absent: an absent member, a
 * JSON {@code null} ({@code "null"}) and an object are three different things. The whole-body assertion checks that the client sent no
 * member beyond the expected ones. Expected text that is not valid JSON, or that has text after the JSON value, is a
 * mistake of the test and throws {@link IllegalArgumentException}, not an {@link AssertionError}.</p>
 *
 * <p>The methods that take an {@link OperationDescriptor} encode the request with {@link OperationDescriptor#encodeRequest(JsonMapper)}
 * and the mapper that is passed, which also reads the expected text. The methods that take a {@link RecordedRequest} read the expected
 * text with the default mapper that Micronaut finds on the class path, as {@link RequestMatcher#variables(String)} does. A body that is
 * not JSON, text after the first JSON value included, has no members, so every member is absent, and a whole-body assertion on it
 * fails.</p>
 *
 * <p>The text of a request and the expected text of an assertion are wire text, and a byte order mark at the start of it makes it
 * invalid JSON. A body with one has no members, and expected text with one is a mistake of the test. A member that a body sends twice is
 * read once, with its last value, so the assertions cannot see the duplicate.</p>
 */
@Experimental
public final class WireAssertions {

    private WireAssertions() {
    }

    /**
     * Asserts the {@code operationName} of a recorded request.
     *
     * @param request  the request
     * @param expected the expected name, or {@code null} for a request that has no {@code operationName} member
     * @throws AssertionError        when the name differs
     * @throws IllegalStateException when no JSON implementation is on the class path
     * @throws NullPointerException  when the request is {@code null}
     */
    public static void assertOperationName(RecordedRequest request, @Nullable String expected) {
        assertMember(of(request), "operationName", expected == null ? null : quoted(expected), JsonText.defaultMapper());
    }

    /**
     * Asserts the {@code variables} of a recorded request.
     *
     * @param request      the request
     * @param expectedJson the expected variables as JSON text, or {@code null} for a request that has no {@code variables} member
     * @throws AssertionError           when the variables differ, naming each differing path
     * @throws IllegalArgumentException when the expected text is not valid JSON
     * @throws IllegalStateException    when no JSON implementation is on the class path
     * @throws NullPointerException     when the request is {@code null}
     */
    public static void assertVariables(RecordedRequest request, @Nullable String expectedJson) {
        assertMember(of(request), "variables", expectedJson, JsonText.defaultMapper());
    }

    /**
     * Asserts the {@code extensions} of a recorded request.
     *
     * @param request      the request
     * @param expectedJson the expected extensions as JSON text, or {@code null} for a request that has no {@code extensions} member
     * @throws AssertionError           when the extensions differ, naming each differing path
     * @throws IllegalArgumentException when the expected text is not valid JSON
     * @throws IllegalStateException    when no JSON implementation is on the class path
     * @throws NullPointerException     when the request is {@code null}
     */
    public static void assertExtensions(RecordedRequest request, @Nullable String expectedJson) {
        assertMember(of(request), "extensions", expectedJson, JsonText.defaultMapper());
    }

    /**
     * Asserts the whole body of a recorded request, so that a member that the client sent beyond the expected ones fails too.
     *
     * @param request      the request
     * @param expectedJson the expected body as JSON text
     * @throws AssertionError           when the body is not JSON or differs, naming each differing path
     * @throws IllegalArgumentException when the expected text is not valid JSON
     * @throws IllegalStateException    when no JSON implementation is on the class path
     * @throws NullPointerException     when the request or the text is {@code null}
     */
    public static void assertBody(RecordedRequest request, String expectedJson) {
        assertWhole(of(request), expectedJson, JsonText.defaultMapper());
    }

    /**
     * Asserts the {@code operationName} that an operation encodes.
     *
     * @param operation the operation
     * @param mapper    the mapper that encodes the request
     * @param expected  the expected name, or {@code null} for a request that has no {@code operationName} member
     * @throws AssertionError       when the name differs
     * @throws NullPointerException when the operation or the mapper is {@code null}
     */
    public static void assertOperationName(OperationDescriptor<?, ?> operation, JsonMapper mapper, @Nullable String expected) {
        assertMember(encoded(operation, mapper), "operationName", expected == null ? null : quoted(expected), mapper);
    }

    /**
     * Asserts the {@code variables} that an operation encodes.
     *
     * @param operation    the operation
     * @param mapper       the mapper that encodes the request and reads the expected text
     * @param expectedJson the expected variables as JSON text, or {@code null} for a request that has no {@code variables} member
     * @throws AssertionError           when the variables differ, naming each differing path
     * @throws IllegalArgumentException when the expected text is not valid JSON
     * @throws NullPointerException     when the operation or the mapper is {@code null}
     */
    public static void assertVariables(OperationDescriptor<?, ?> operation, JsonMapper mapper, @Nullable String expectedJson) {
        assertMember(encoded(operation, mapper), "variables", expectedJson, mapper);
    }

    /**
     * Asserts the {@code extensions} that an operation encodes. The descriptors that the generator writes encode none, so this is for a
     * descriptor of your own that overrides {@link OperationDescriptor#encodeRequest(JsonMapper)}.
     *
     * @param operation    the operation
     * @param mapper       the mapper that encodes the request and reads the expected text
     * @param expectedJson the expected extensions as JSON text, or {@code null} for a request that has no {@code extensions} member
     * @throws AssertionError           when the extensions differ, naming each differing path
     * @throws IllegalArgumentException when the expected text is not valid JSON
     * @throws NullPointerException     when the operation or the mapper is {@code null}
     */
    public static void assertExtensions(OperationDescriptor<?, ?> operation, JsonMapper mapper, @Nullable String expectedJson) {
        assertMember(encoded(operation, mapper), "extensions", expectedJson, mapper);
    }

    /**
     * Asserts the whole body that an operation encodes: {@code query}, {@code operationName} and {@code variables}, and anything that
     * the descriptor adds.
     *
     * @param operation    the operation
     * @param mapper       the mapper that encodes the request and reads the expected text
     * @param expectedJson the expected body as JSON text
     * @throws AssertionError           when the body is not JSON or differs, naming each differing path
     * @throws IllegalArgumentException when the expected text is not valid JSON
     * @throws NullPointerException     when the operation, the mapper or the text is {@code null}
     */
    public static void assertBody(OperationDescriptor<?, ?> operation, JsonMapper mapper, String expectedJson) {
        assertWhole(encoded(operation, mapper), expectedJson, mapper);
    }

    private static Wire of(RecordedRequest request) {
        Objects.requireNonNull(request, "request");
        return new Wire("request #" + request.sequence() + " (" + request.method() + " " + request.path() + ")", request.body(),
                request.bodyJson());
    }

    private static Wire encoded(OperationDescriptor<?, ?> operation, JsonMapper mapper) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(mapper, "mapper");
        byte[] body = operation.encodeRequest(mapper);
        return new Wire("the request that operation " + operation.getName() + " encodes", new String(body, StandardCharsets.UTF_8),
                JsonText.parseOrNull(mapper, body));
    }

    private static String quoted(String text) {
        return JsonText.quote(text);
    }

    private static void assertMember(Wire wire, String member, @Nullable String expectedJson, JsonMapper mapper) {
        JsonNode expected = expectedJson == null ? null : parseExpected(mapper, expectedJson);
        JsonNode actual = wire.member(member);
        fail(wire, "the \"" + member + "\" member", "$." + member, expected, actual);
    }

    private static void assertWhole(Wire wire, String expectedJson, JsonMapper mapper) {
        Objects.requireNonNull(expectedJson, "expectedJson");
        JsonNode expected = parseExpected(mapper, expectedJson);
        if (wire.tree() == null) {
            throw new AssertionError(wire.origin() + ": the body is not JSON, but the text \"" + wire.text() + "\"");
        }
        fail(wire, "the body", "$", expected, wire.tree());
    }

    // throws an AssertionError that lists the differing paths, when there are any
    private static void fail(Wire wire, String subject, String path, @Nullable JsonNode expected, @Nullable JsonNode actual) {
        List<String> differences = JsonDiff.differences(path, expected, actual);
        if (differences.isEmpty()) {
            return;
        }
        StringBuilder message = new StringBuilder(wire.origin()).append(": ").append(subject).append(" differs from the expected JSON at ")
                .append(differences.size()).append(differences.size() == 1 ? " path:" : " paths:");
        differences.forEach(line -> message.append("\n  ").append(line));
        message.append("\nexpected: ").append(expected == null ? "(absent)" : JsonText.render(expected));
        message.append("\nactual:   ").append(actual == null ? "(absent)" : JsonText.render(actual));
        throw new AssertionError(message.toString());
    }

    private static JsonNode parseExpected(JsonMapper mapper, String expectedJson) {
        return JsonText.parseOrThrow(mapper, expectedJson, "the expected text");
    }

    // a request body as the assertions see it: where it came from, its text and its tree, which is null when the text is not JSON
    private record Wire(String origin, String text, @Nullable JsonNode tree) {

        @Nullable JsonNode member(String name) {
            return tree != null && tree.isObject() ? tree.get(name) : null;
        }
    }
}
