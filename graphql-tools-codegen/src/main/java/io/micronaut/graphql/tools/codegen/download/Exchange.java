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
package io.micronaut.graphql.tools.codegen.download;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/** The HTTP exchange of a download: one POST with a JSON body, no redirect, and the status and the body as they come. */
final class Exchange {

    /** The most bytes of an answer that are read: far above any schema, and a bound for a server that never stops. */
    static final long MAX_BODY_BYTES = 64L * 1024 * 1024;

    private static final Pattern MEDIA_TYPE = Pattern.compile("[a-z0-9.+-]{1,64}/[a-z0-9.+-]{1,64}");

    private Exchange() {
    }

    /**
     * Posts the body to the endpoint of the request. The headers are the two defaults, replaced by the configured ones of the same
     * name. A redirect is not followed, because a configured header would go to the host that the answer names. The read timeout
     * bounds the wait for the answer of the server, and the whole exchange, body included, ends after the connect timeout and the read
     * timeout together: the JDK client applies a request timeout to the headers of the answer only, so a server that stops in the
     * middle of its body would otherwise hold the build.
     *
     * @param request the endpoint, headers and timeouts
     * @param body the JSON body to post
     * @return the status and the text of the answer
     * @throws SchemaDownloadException when the server cannot be reached, or does not answer in time
     */
    static Response post(SchemaDownloadRequest request, String body) {
        return post(request, body, MAX_BODY_BYTES);
    }

    /**
     * Posts the body like {@link #post(SchemaDownloadRequest, String)}, with another limit for the answer.
     *
     * @param request the endpoint, headers and timeouts
     * @param body the JSON body to post
     * @param maxBodyBytes the most bytes of the answer to read
     * @return the status and the text of the answer
     * @throws SchemaDownloadException when the server cannot be reached, does not answer in time, or answers with more bytes than the limit
     */
    static Response post(SchemaDownloadRequest request, String body, long maxBodyBytes) {
        Redaction redaction = Redaction.of(request);
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.put("Content-Type", "application/json");
        headers.put("Accept", "application/graphql-response+json, application/json;q=0.9");
        headers.putAll(request.headers());
        HttpRequest.Builder builder = HttpRequest.newBuilder(request.endpoint())
                .timeout(request.readTimeout())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        headers.forEach((name, value) -> {
            try {
                builder.header(name, value);
            } catch (IllegalArgumentException e) {
                // the message of the JDK can repeat the value
                throw new SchemaDownloadException("The HTTP client rejects the header " + name + ".");
            }
        });
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(request.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        String shown = SchemaDownloadRequest.display(request.endpoint());
        CompletableFuture<HttpResponse<byte[]>> exchange = client.sendAsync(builder.build(), responseInfo -> new CappedBody(maxBodyBytes));
        try {
            HttpResponse<byte[]> response = exchange.get(request.connectTimeout().plus(request.readTimeout()).toMillis(), TimeUnit.MILLISECONDS);
            return new Response(response.statusCode(), mediaType(response.headers().firstValue("Content-Type").orElse("")),
                    new String(response.body(), StandardCharsets.UTF_8));
        } catch (TimeoutException e) {
            exchange.cancel(true);
            throw timedOut(request, shown, e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof HttpTimeoutException) {
                throw timedOut(request, shown, cause);
            }
            if (cause instanceof BodyTooLarge) {
                throw new SchemaDownloadException("The GraphQL endpoint " + shown + " sent more than " + maxBodyBytes
                        + " bytes. That is no schema, so the download stops.");
            }
            if (cause instanceof IOException io) {
                throw new SchemaDownloadException("Cannot reach the GraphQL endpoint " + shown + ": " + redaction.apply(describe(io)),
                        localCause(io));
            }
            // the message above is redacted, the cause is not: a stack trace prints it
            throw new SchemaDownloadException("The download from " + shown + " failed: " + redaction.apply(describe(cause)));
        } catch (InterruptedException e) {
            exchange.cancel(true);
            Thread.currentThread().interrupt();
            throw new SchemaDownloadException("The download from " + shown + " was interrupted.", e);
        }
    }

    /** The media type of a {@code Content-Type} value, in lower case and without its parameters, or an empty text when it has none. */
    private static String mediaType(String contentType) {
        String type = contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        return MEDIA_TYPE.matcher(type).matches() ? type : "";
    }

    /**
     * The cause to attach to an exception, or {@code null}. A stack trace (Maven {@code -e}) prints the message of every cause, and
     * the message of an exception that came from reading the answer can hold text of the server, which can echo a secret. Only the
     * failures to connect and the time-outs have a message of the JDK alone.
     */
    private static Throwable localCause(Throwable cause) {
        return cause instanceof ConnectException || cause instanceof UnknownHostException || cause instanceof NoRouteToHostException
                || cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException ? cause : null;
    }

    private static SchemaDownloadException timedOut(SchemaDownloadRequest request, String shown, Throwable cause) {
        return new SchemaDownloadException("The GraphQL endpoint " + shown + " did not answer in time (connect timeout "
                + request.connectTimeout() + ", read timeout " + request.readTimeout() + ").", cause);
    }

    private static String describe(Throwable e) {
        String message = e.getMessage();
        return e.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : " (" + message + ")");
    }

    /** The answer is longer than the limit. */
    private static final class BodyTooLarge extends RuntimeException {
        private static final long serialVersionUID = 1L;

        BodyTooLarge() {
            super("the body is too large", null, false, false);
        }
    }

    /** Collects the body up to a limit, and ends the exchange with {@link BodyTooLarge} when the server sends more. */
    private static final class CappedBody implements HttpResponse.BodySubscriber<byte[]> {

        private final long limit;
        private final ByteArrayOutputStream collected = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;

        CappedBody(long limit) {
            this.limit = limit;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            if (this.subscription != null) {
                subscription.cancel();
                return;
            }
            this.subscription = subscription;
            subscription.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            if (result.isDone()) {
                return;
            }
            for (ByteBuffer buffer : buffers) {
                if (collected.size() + (long) buffer.remaining() > limit) {
                    subscription.cancel();
                    result.completeExceptionally(new BodyTooLarge());
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                collected.write(chunk, 0, chunk.length);
            }
        }

        @Override
        public void onError(Throwable throwable) {
            result.completeExceptionally(throwable);
        }

        @Override
        public void onComplete() {
            result.complete(collected.toByteArray());
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return result;
        }
    }

    /**
     * The answer of the server.
     *
     * @param status the HTTP status code
     * @param contentType the media type of the answer, without parameters, or an empty text when it has none or none that is well formed
     * @param body the text of the body
     */
    record Response(int status, String contentType, String body) {
    }
}
