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
package io.micronaut.graphql.tools.client.exceptions;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.convert.ConversionService;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.simple.SimpleHttpHeaders;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;

/**
 * The call failed below GraphQL: a connection error, a timeout, or an HTTP response that is not a GraphQL response.
 *
 * @since 1.0.0
 */
public class GraphQLTransportException extends GraphQLClientException {

    /** The code of a failure that is not a timeout. */
    public static final String CODE = "transport-error";

    /** The code of a timeout. */
    public static final String TIMEOUT_CODE = "transport-timeout";

    /** The value of {@link #getStatus()} when no HTTP response was received. */
    public static final int NO_STATUS = -1;

    /** The most characters of the response body that {@link #getBody()} holds. */
    public static final int MAX_BODY_LENGTH = 1024;

    private static final int MAX_MESSAGE_LENGTH = 256;

    private static final long serialVersionUID = 1L;

    private final int status;
    private final String body;
    private final transient HttpHeaders headers;
    private final boolean timeout;
    private final transient @Nullable GraphQLResponse<?> response;

    /**
     * Creates an exception.
     *
     * @param message the message, without the code
     * @param status  the HTTP status, or {@link #NO_STATUS}
     * @param headers the headers of the HTTP response, or {@code null} when there is none
     * @param timeout whether the call timed out
     * @param cause   the cause, or {@code null}
     */
    public GraphQLTransportException(String message, int status, @Nullable HttpHeaders headers, boolean timeout, @Nullable Throwable cause) {
        this(message, status, headers, null, timeout, cause);
    }

    /**
     * Creates an exception that carries the body of the HTTP response.
     *
     * @param message the message, without the code
     * @param status  the HTTP status, or {@link #NO_STATUS}
     * @param headers the headers of the HTTP response, or {@code null} when there is none
     * @param body    the body of the HTTP response, or {@code null} when there is none; only its first {@link #MAX_BODY_LENGTH} characters are kept
     * @param timeout whether the call timed out
     * @param cause   the cause, or {@code null}
     */
    public GraphQLTransportException(String message, int status, @Nullable HttpHeaders headers, @Nullable String body, boolean timeout,
                                     @Nullable Throwable cause) {
        this(message, status, headers, body, null, timeout, cause);
    }

    /**
     * Creates an exception that carries the body of the HTTP response and, when the body is a GraphQL response, the decoded response.
     *
     * @param message  the message, without the code
     * @param status   the HTTP status, or {@link #NO_STATUS}
     * @param headers  the headers of the HTTP response, or {@code null} when there is none
     * @param body     the body of the HTTP response, or {@code null} when there is none; only its first {@link #MAX_BODY_LENGTH} characters are kept
     * @param response the decoded response, or {@code null} when the body is not a GraphQL response
     * @param timeout  whether the call timed out
     * @param cause    the cause, or {@code null}
     * @since 2.0.0
     */
    public GraphQLTransportException(String message, int status, @Nullable HttpHeaders headers, @Nullable String body,
                                     @Nullable GraphQLResponse<?> response, boolean timeout, @Nullable Throwable cause) {
        super(timeout ? TIMEOUT_CODE : CODE, message, cause);
        this.body = body == null ? "" : body.length() > MAX_BODY_LENGTH ? body.substring(0, MAX_BODY_LENGTH) : body;
        this.status = status;
        this.headers = headers == null ? new SimpleHttpHeaders(ConversionService.SHARED) : headers;
        this.timeout = timeout;
        this.response = response;
    }

    /**
     * Returns the HTTP status.
     *
     * @return the status code, or {@link #NO_STATUS} when no HTTP response was received
     */
    public int getStatus() {
        return status;
    }

    /**
     * Returns the headers of the HTTP response.
     *
     * @return the headers, empty when no HTTP response was received; {@code null} only on an exception that was deserialized,
     *         because the headers are not serialized
     */
    public HttpHeaders getHeaders() {
        return headers;
    }

    /**
     * Returns the start of the body of the HTTP response, which is the raw text when the body is not a GraphQL response.
     *
     * @return at most {@link #MAX_BODY_LENGTH} characters of the body, empty when there is no body
     */
    public String getBody() {
        return body;
    }

    /**
     * Tells whether the call timed out.
     *
     * @return {@code true} for a timeout
     */
    public boolean isTimeout() {
        return timeout;
    }

    /**
     * Returns the decoded response, when the body of the HTTP response is a GraphQL response: an error status that
     * {@code failOnErrorStatus} or {@link GraphQLResponse#requireSuccessStatus()} turned into this exception. Its errors and partial data
     * are there, so a caller does not parse {@link #getBody()}.
     *
     * @return the response, or {@code null} for a failure whose body is not a GraphQL response, and for a connection error or a timeout
     * @since 2.0.0
     */
    public @Nullable GraphQLResponse<?> getResponse() {
        return response;
    }

    /**
     * The failure of a response whose status is an error and whose body is a GraphQL response, for {@code failOnErrorStatus} and for
     * {@link GraphQLResponse#requireSuccessStatus()}. Library code only.
     *
     * @param setting  the name of the check that failed, as the message shows it
     * @param http     the HTTP response
     * @param body     the raw body, or {@code null} when there is none
     * @param response the decoded response, which the exception carries
     * @return the exception to throw
     */
    @Internal
    public static GraphQLTransportException errorStatus(String setting, HttpResponse<?> http, byte @Nullable [] body, GraphQLResponse<?> response) {
        String detail = response.errors().isEmpty()
                ? "the body holds GraphQL data"
                : "the body holds GraphQL errors: " + abbreviate(response.errors().get(0).message());
        return new GraphQLTransportException("The server answered " + http.code() + ": the status is an error (" + setting + ") and " + detail,
                http.code(), http.getHeaders(), bodyPrefix(body), response, false, null);
    }

    /**
     * The start of a raw body as text, long enough for {@link #MAX_BODY_LENGTH} characters. Library code only.
     *
     * @param body the raw body, or {@code null}
     * @return the text, or {@code null} when there is no body
     */
    @Internal
    public static @Nullable String bodyPrefix(byte @Nullable [] body) {
        if (body == null) {
            return null;
        }
        int length = Math.min(body.length, MAX_BODY_LENGTH * 4);
        return new String(body, 0, length, StandardCharsets.UTF_8);
    }

    /**
     * Makes server text safe for a log line: every run of whitespace and control characters becomes one space, and the result is cut
     * to {@link #MAX_MESSAGE_LENGTH} characters.
     */
    private static String abbreviate(String message) {
        StringBuilder text = new StringBuilder(Math.min(message.length(), MAX_MESSAGE_LENGTH + 1));
        boolean space = true;
        for (int i = 0; i < message.length() && text.length() <= MAX_MESSAGE_LENGTH; i++) {
            char c = message.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                if (!space) {
                    text.append(' ');
                    space = true;
                }
            } else {
                text.append(c);
                space = false;
            }
        }
        int end = text.length();
        if (end > 0 && text.charAt(end - 1) == ' ') {
            text.setLength(--end);
        }
        return end <= MAX_MESSAGE_LENGTH ? text.toString() : text.substring(0, MAX_MESSAGE_LENGTH) + "...";
    }
}
