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
package io.micronaut.graphql.tools.client.internal;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.http.HttpResponse;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides, from the status and the body, whether an HTTP response is a GraphQL response or a transport failure.
 */
@Internal
final class ResponseClassifier {

    private static final int MAX_CAUSES = 8;
    private static final int MAX_MESSAGE_LENGTH = 256;
    /**
     * The message of the {@code IllegalArgumentException} that {@code io.micronaut.http.HttpStatus#valueOf(int)} (micronaut-http, 4.10.x)
     * throws for a code outside the {@code HttpStatus} enum. The JDK transport calls it while it builds the response, so a status such as
     * 520, 521, 523 to 527, 419, 499 or 599 fails inside the transport, before the client sees the response.
     */
    private static final Pattern REJECTED_STATUS = Pattern.compile("^Invalid HTTP status code: (\\d{3})$");

    private ResponseClassifier() {
    }

    static GraphQLResponse<?> classify(GraphQLCodec codec, Argument<?> responseType, boolean unwrap, boolean failOnErrorStatus,
                                       HttpResponse<?> http, @Nullable byte[] body) {
        int status = http.code();
        boolean success = status >= 200 && status < 300;
        boolean failure = status >= 400 && status < 600 && status != 404;
        if (!(success || failure)) {
            throw notGraphQL(http, body, status == 404 ? "404 means that the endpoint does not exist" : "this status never carries a GraphQL response", null);
        }
        if (!startsObject(body)) {
            throw notGraphQL(http, body, "the body is not a GraphQL response", null);
        }
        GraphQLResponse<?> response;
        try {
            response = codec.decode(body, responseType, unwrap);
        } catch (GraphQLClientException e) {
            if (success) {
                throw e;
            }
            throw notGraphQL(http, body, "the body is not a GraphQL response", e);
        }
        if (!response.hasData() && response.errors().isEmpty()) {
            throw notGraphQL(http, body, "the body has neither data nor errors", null);
        }
        if (failure && failOnErrorStatus) {
            throw errorStatus(http, body, response);
        }
        return response.withHttpResponse(http);
    }

    static GraphQLClientException transportFailure(Throwable failure) {
        if (failure instanceof GraphQLClientException e) {
            return e;
        }
        boolean timeout = false;
        int rejectedStatus = GraphQLTransportException.NO_STATUS;
        Throwable cause = failure;
        for (int i = 0; i < MAX_CAUSES && cause != null && !timeout; i++, cause = cause.getCause()) {
            timeout = cause.getClass().getSimpleName().endsWith("TimeoutException");
            if (rejectedStatus == GraphQLTransportException.NO_STATUS && cause instanceof IllegalArgumentException && cause.getMessage() != null) {
                Matcher matcher = REJECTED_STATUS.matcher(cause.getMessage());
                if (matcher.matches()) {
                    rejectedStatus = Integer.parseInt(matcher.group(1));
                }
            }
        }
        if (rejectedStatus != GraphQLTransportException.NO_STATUS) {
            return new GraphQLTransportException("The server answered " + rejectedStatus + ", but the HTTP transport rejected that status before "
                    + "the client could read the response; if exception-on-error-status is on for this client, set it to false to read such a "
                    + "response as a value (micronaut.http.services.<id>.exception-on-error-status, or "
                    + "HttpClientConfiguration#setExceptionOnErrorStatus)", rejectedStatus, null, false, failure);
        }
        String message = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        return new GraphQLTransportException((timeout ? "The call timed out: " : "The call failed: ") + message,
                GraphQLTransportException.NO_STATUS, null, timeout, failure);
    }

    private static GraphQLTransportException notGraphQL(HttpResponse<?> http, @Nullable byte[] body, String reason, @Nullable Throwable cause) {
        return new GraphQLTransportException("The server answered " + http.code() + ": " + reason, http.code(), http.getHeaders(), prefix(body), false,
                cause);
    }

    private static GraphQLTransportException errorStatus(HttpResponse<?> http, @Nullable byte[] body, GraphQLResponse<?> response) {
        String detail = response.errors().isEmpty()
                ? "the body holds GraphQL data"
                : "the body holds GraphQL errors: " + abbreviate(response.errors().get(0).message());
        return new GraphQLTransportException("The server answered " + http.code() + ": the status is an error (failOnErrorStatus) and " + detail,
                http.code(), http.getHeaders(), prefix(body), false, null);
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

    private static @Nullable String prefix(@Nullable byte[] body) {
        if (body == null) {
            return null;
        }
        int length = Math.min(body.length, GraphQLTransportException.MAX_BODY_LENGTH * 4);
        return new String(body, 0, length, StandardCharsets.UTF_8);
    }

    private static boolean startsObject(@Nullable byte[] body) {
        if (body == null) {
            return false;
        }
        int i = 0;
        if (body.length >= 3 && (body[0] & 0xFF) == 0xEF && (body[1] & 0xFF) == 0xBB && (body[2] & 0xFF) == 0xBF) {
            i = 3;
        }
        while (i < body.length && (body[i] == ' ' || body[i] == '\n' || body[i] == '\r' || body[i] == '\t')) {
            i++;
        }
        return i < body.length && body[i] == '{';
    }
}
