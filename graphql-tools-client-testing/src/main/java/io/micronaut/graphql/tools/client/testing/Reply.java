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
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * What the stub server answers: an HTTP {@link Response}, a dropped connection ({@link Disconnect}, {@link Truncated}) or another
 * reply after a pause ({@link Delayed}). Build one with the static factories and refine a {@link Response} with its {@code with...}
 * methods; every {@code with...} method returns a new value.
 *
 * <p>Bodies and cookies are raw strings on purpose: a test of a client often needs a malformed body or an odd {@code Set-Cookie}
 * line, which a builder would hide. Bodies are UTF-8 text.</p>
 *
 * <p>A reply is checked where it is built, so that a mistake of the test fails at the line that made it and not as a dropped
 * connection: a {@code null}, a header name that is not an HTTP token (RFC 9110: one or more of the letters, digits and
 * {@code !#$%&'*+-.^_`|~}, so no colon, space, control character or non-ASCII character, and not empty), a header name or value with a
 * CR or LF, a negative delay, a {@code 204} or {@code 304} response with a body (such a response has none) and a truncated reply
 * without two bytes of body throw. The other raw text is written as given, a header value included, so a value that the JDK refuses to
 * write, such as a non-ASCII one, is answered with a {@code 500} that starts with {@code the reply could not be written}.</p>
 *
 * <p>A reply to a {@code HEAD} request drops its body: the status and the headers are sent and no body follows, as HTTP says.</p>
 */
@Experimental
public sealed interface Reply permits Reply.Response, Reply.Disconnect, Reply.Truncated, Reply.Delayed {

    /**
     * A {@code 200} response with {@code Content-Type: application/json} and {@code body} as it is: any text, also invalid JSON.
     *
     * @param body the raw body
     * @return the response
     */
    static Response json(String body) {
        return json(200, body);
    }

    /**
     * A response with this status, {@code Content-Type: application/json} and {@code body} as it is: any text, also invalid JSON. It is
     * the reply for an error status with a GraphQL body, such as a {@code 400} with an {@code errors} member.
     *
     * @param status the HTTP status, from 200 to 599; a {@code 204} or {@code 304} needs an empty body
     * @param body   the raw body
     * @return the response
     * @throws IllegalArgumentException when the status is out of range, or is {@code 204} or {@code 304} and the body is not empty
     * @throws NullPointerException     when the body is {@code null}
     */
    static Response json(int status, String body) {
        return new Response(status, Map.of("Content-Type", List.of("application/json")), body);
    }

    /**
     * A {@code 200} response with the body <code>{"data": dataJson}</code>.
     *
     * @param dataJson the JSON text of the {@code data} member
     * @return the response
     * @throws NullPointerException when the text is {@code null}
     */
    static Response data(String dataJson) {
        Objects.requireNonNull(dataJson, "dataJson");
        return json("{\"data\":" + dataJson + "}");
    }

    /**
     * A {@code 200} response with the body <code>{"errors":[{"message": message}]}</code>, the message escaped as JSON.
     *
     * @param message the message of the one error
     * @return the response
     */
    static Response error(String message) {
        return json("{\"errors\":[{\"message\":" + JsonText.quote(message) + "}]}");
    }

    /**
     * A response with this status, no header and an empty body.
     *
     * @param status the HTTP status, from 200 to 599
     * @return the response
     * @throws IllegalArgumentException when the status is out of range
     */
    static Response status(int status) {
        return new Response(status, Map.of(), "");
    }

    /**
     * A response with this status, a {@code Location} header and an empty body.
     *
     * @param status   the HTTP status, from 200 to 599
     * @param location the value of the {@code Location} header
     * @return the response
     * @throws IllegalArgumentException when the status is out of range or the location has a CR or LF
     * @throws NullPointerException     when the location is {@code null}
     */
    static Response redirect(int status, String location) {
        return status(status).withHeader("Location", location);
    }

    /**
     * Closes the connection without writing a byte, so the client sees a transport failure before any status.
     *
     * @return the reply
     */
    static Disconnect disconnect() {
        return new Disconnect();
    }

    /**
     * Sends the status and headers of {@code response} with the full {@code Content-Length}, then half of the body, and closes the
     * connection, so the client sees a body that ends early. A truncated reply to a {@code HEAD} request is sent as a complete reply
     * without a body, as every reply to {@code HEAD} is.
     *
     * @param response the response to cut short, with a body of at least two bytes
     * @return the reply
     * @throws IllegalArgumentException when the body is shorter than two bytes
     * @throws NullPointerException     when the response is {@code null}
     */
    static Truncated truncated(Response response) {
        return new Truncated(response);
    }

    /**
     * Waits for {@code delay} and then sends {@code then}. The wait ends early, and nothing is sent, when the server is reset or closed.
     *
     * @param delay the pause
     * @param then  the reply after the pause
     * @return the reply
     * @throws IllegalArgumentException when the delay is negative
     * @throws NullPointerException     when the delay or the reply is {@code null}
     */
    static Delayed delayed(Duration delay, Reply then) {
        return new Delayed(delay, then);
    }

    /**
     * The same as {@link #delayed(Duration, Reply) delayed(delay, this)}, for a fluent call.
     *
     * @param delay the pause
     * @return the reply
     * @throws IllegalArgumentException when the delay is negative
     * @throws NullPointerException     when the delay is {@code null}
     */
    default Delayed after(Duration delay) {
        return delayed(delay, this);
    }

    /**
     * An HTTP response. A {@code 204} or {@code 304} response has no body, so its body must be empty.
     *
     * @param status  the HTTP status, from 200 to 599
     * @param headers the headers in the order they are written; a name with several values is written as several lines; a name is an
     *                HTTP token and no name or value has a CR or LF
     * @param body    the body text, sent as UTF-8; empty for a {@code 204} or {@code 304}
     * <p>The constructor throws {@link IllegalArgumentException} when the status is out of range, a header name is not an HTTP
     * token, a header name or value has a CR or LF, or the status is {@code 204} or {@code 304} and the body is not empty
     * <p>The constructor throws {@link NullPointerException} when the headers, a name, a value or the body is {@code null}
     */
    record Response(int status, Map<String, List<String>> headers, String body) implements Reply {

        private static final String TOKEN_SYMBOLS = "!#$%&'*+-.^_`|~";

        // checks the status, the body and the header text, and takes an immutable copy of the headers
        public Response {
            if (status < 200 || status > 599) {
                throw new IllegalArgumentException("the status must be from 200 to 599, got " + status);
            }
            Objects.requireNonNull(headers, "headers");
            Objects.requireNonNull(body, "body");
            if ((status == 204 || status == 304) && !body.isEmpty()) {
                throw new IllegalArgumentException("a " + status + " response has no body, but the body has " + body.length()
                        + " characters");
            }
            Map<String, List<String>> copy = new LinkedHashMap<>();
            headers.forEach((name, values) -> {
                Objects.requireNonNull(name, "a header name");
                Objects.requireNonNull(values, "the values of header " + name);
                checkLine("header name", name);
                checkToken(name);
                List<String> lines = List.copyOf(values);
                lines.forEach(value -> checkLine("value of header " + name, value));
                copy.put(name, lines);
            });
            headers = Collections.unmodifiableMap(copy);
        }

        // a CR or LF in a header would end the line early and start another one: the JDK refuses to write it
        private static void checkLine(String what, String text) {
            if (text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0) {
                throw new IllegalArgumentException("the " + what + " must not contain CR or LF, got \""
                        + text.replace("\r", "\\r").replace("\n", "\\n") + "\"");
            }
        }

        // the JDK would write any other name as it is, or refuse it only when the reply is sent: a name with a colon or a space is no
        // header
        private static void checkToken(String name) {
            if (name.isEmpty() || !name.chars().allMatch(Response::isTokenCharacter)) {
                throw new IllegalArgumentException("a header name must be an HTTP token (RFC 9110: letters, digits and "
                        + TOKEN_SYMBOLS + ", not empty), got \"" + name + "\"");
            }
        }

        // tchar of RFC 9110: an ASCII letter or digit, or one of the symbols
        private static boolean isTokenCharacter(int c) {
            return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || TOKEN_SYMBOLS.indexOf(c) >= 0;
        }

        /**
         * Returns a copy with this status.
         *
         * @param status the HTTP status, from 200 to 599
         * @return the copy
         */
        public Response withStatus(int status) {
            return new Response(status, headers, body);
        }

        /**
         * Returns a copy with one more header line. A repeated name is a repeated line.
         *
         * @param name  the header name
         * @param value the header value
         * @return the copy
         * @throws IllegalArgumentException when the name is not an HTTP token, or the name or the value has a CR or LF
         * @throws NullPointerException     when the name or the value is {@code null}
         */
        public Response withHeader(String name, String value) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(value, "value");
            Map<String, List<String>> copy = new LinkedHashMap<>(headers);
            List<String> values = new ArrayList<>(copy.getOrDefault(name, List.of()));
            values.add(value);
            copy.put(name, values);
            return new Response(status, copy, body);
        }

        /**
         * Returns a copy whose {@code Content-Type} is this value, in place of any other.
         *
         * @param contentType the media type
         * @return the copy
         * @throws IllegalArgumentException when it has a CR or LF
         * @throws NullPointerException     when it is {@code null}
         */
        public Response withContentType(String contentType) {
            Map<String, List<String>> copy = new LinkedHashMap<>(headers);
            copy.keySet().removeIf(name -> name.toLowerCase(Locale.ROOT).equals("content-type"));
            copy.put("Content-Type", List.of(contentType));
            return new Response(status, copy, body);
        }

        /**
         * Returns a copy with one more {@code Set-Cookie} line, written as given and not parsed, such as
         * {@code sid=one; Path=/; Max-Age=60}.
         *
         * @param setCookie the raw value of the header
         * @return the copy
         * @throws IllegalArgumentException when it has a CR or LF
         * @throws NullPointerException     when it is {@code null}
         */
        public Response withCookie(String setCookie) {
            return withHeader("Set-Cookie", setCookie);
        }

        /**
         * Returns a copy with this body.
         *
         * @param body the body text
         * @return the copy
         * @throws IllegalArgumentException when the status is {@code 204} or {@code 304} and the body is not empty
         */
        public Response withBody(String body) {
            return new Response(status, headers, body);
        }
    }

    /** Closes the connection without writing a byte. */
    record Disconnect() implements Reply {
    }

    /**
     * Sends the head of a response and half of its body, then closes the connection.
     *
     * @param response the response that is cut short, with a body of at least two bytes
     * <p>The constructor throws {@link IllegalArgumentException} when the body is shorter than two bytes
     * <p>The constructor throws {@link NullPointerException} when the response is {@code null}
     */
    record Truncated(Response response) implements Reply {

        // a body of one byte or none cannot be cut in half
        public Truncated {
            Objects.requireNonNull(response, "response");
            if (response.body().getBytes(StandardCharsets.UTF_8).length < 2) {
                throw new IllegalArgumentException("a truncated reply needs a body of at least two bytes");
            }
        }
    }

    /**
     * Sends another reply after a pause.
     *
     * @param delay the pause
     * @param then  the reply after the pause
     * <p>The constructor throws {@link IllegalArgumentException} when the delay is negative
     * <p>The constructor throws {@link NullPointerException} when the delay or the reply is {@code null}
     */
    record Delayed(Duration delay, Reply then) implements Reply {

        // a null or a negative pause would fail only when the reply is written
        public Delayed {
            Objects.requireNonNull(delay, "delay");
            Objects.requireNonNull(then, "then");
            if (delay.isNegative()) {
                throw new IllegalArgumentException("the delay must not be negative, got " + delay);
            }
        }
    }
}
