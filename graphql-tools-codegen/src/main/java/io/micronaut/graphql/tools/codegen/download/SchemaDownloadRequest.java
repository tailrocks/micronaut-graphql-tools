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

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What a download sends: the endpoint, the headers, the two timeouts and the limit of the response. It is checked when it is made, so that a bad setting fails
 * with a message of its own before any connection is opened. Its {@link #toString()} shows the endpoint as its origin, lists the header
 * names, and never shows a path or a value.
 *
 * @param endpoint       the absolute {@code http} or {@code https} URI of the GraphQL endpoint, without user info
 * @param headers        the headers to send besides {@code Content-Type} and {@code Accept}, by name; a header of the same name
 *                       (in any case) replaces those two
 * @param connectTimeout the longest time to wait for the connection, at most {@link #MAX_TIMEOUT}
 * @param readTimeout    the longest time to wait for the response of the server, at most {@link #MAX_TIMEOUT}
 * @param maxResponseBytes the most bytes of the response that are read, at most {@link #MAX_RESPONSE_BYTES}; a longer response ends the
 *                       download before it is parsed
 */
public record SchemaDownloadRequest(URI endpoint, Map<String, String> headers, Duration connectTimeout, Duration readTimeout,
                                    Long maxResponseBytes) {

    /** The default of the connect timeout. */
    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);

    /** The default of the read timeout. */
    public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(30);

    /** The longest connect timeout and read timeout that a request accepts; a schema download that needs more has another problem. */
    public static final Duration MAX_TIMEOUT = Duration.ofHours(1);

    /**
     * The default of the limit of the response: 16 MiB, which holds the introspection result of a schema of about 800 types of 25 fields
     * each, with arguments and descriptions. What is parsed is bounded too, to one value per 8 bytes of the limit.
     */
    public static final long DEFAULT_MAX_RESPONSE_BYTES = 16L * 1024 * 1024;

    /** The largest limit of the response that a request accepts: the response is held in memory as bytes and as text. */
    public static final long MAX_RESPONSE_BYTES = 256L * 1024 * 1024;

    /** What follows the origin of the endpoint wherever it is shown. */
    static final String PATH_NOT_SHOWN = " (path not shown)";

    /** The characters of a header name (RFC 9110, token). */
    private static final Pattern TOKEN = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");

    /** The headers that the JDK HTTP client sets itself, and refuses to send from a caller. */
    private static final Set<String> RESTRICTED = Set.of("connection", "content-length", "expect", "host", "upgrade");

    /**
     * Checks the request and takes a copy of the headers.
     *
     * @throws SchemaDownloadException when a setting is invalid
     */
    public SchemaDownloadRequest {
        if (endpoint == null || !endpoint.isAbsolute() || endpoint.getHost() == null
                || !("http".equalsIgnoreCase(endpoint.getScheme()) || "https".equalsIgnoreCase(endpoint.getScheme()))) {
            throw new SchemaDownloadException("The endpoint must be an absolute http or https URL with a host, but it is "
                    + (endpoint == null ? "not set" : display(endpoint)) + ".");
        }
        if (endpoint.getUserInfo() != null) {
            throw new SchemaDownloadException("The endpoint " + display(endpoint)
                    + " has user info. Send credentials in a header instead; the HTTP client does not use user info.");
        }
        connectTimeout = positive("connectTimeout", connectTimeout, DEFAULT_CONNECT_TIMEOUT);
        readTimeout = positive("readTimeout", readTimeout, DEFAULT_READ_TIMEOUT);
        maxResponseBytes = positive("maxResponseBytes", maxResponseBytes);
        Map<String, String> checked = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        if (headers != null) {
            headers.forEach((name, value) -> {
                if (name == null || !TOKEN.matcher(name).matches()) {
                    throw new SchemaDownloadException("The header name '" + name + "' is not a valid HTTP header name.");
                }
                if (RESTRICTED.contains(name.toLowerCase(Locale.ROOT))) {
                    throw new SchemaDownloadException("The header " + name + " is set by the HTTP client and cannot be configured.");
                }
                if (!seen.add(name.toLowerCase(Locale.ROOT))) {
                    throw new SchemaDownloadException("The header " + name + " is configured twice, with names that differ only in case.");
                }
                if (value == null || value.chars().anyMatch(c -> c == '\r' || c == '\n' || c == 0)) {
                    throw new SchemaDownloadException("The value of the header " + name
                            + (value == null ? " is not set." : " has a line break or a NUL character."));
                }
                checked.put(name, value);
            });
        }
        headers = Collections.unmodifiableMap(checked);
    }

    /**
     * Makes a request from the text of an endpoint, with the default for a timeout or a limit that is {@code null}.
     *
     * @param endpoint       the endpoint, for example {@code https://example.com/graphql}
     * @param headers        the headers, may be {@code null}
     * @param connectTimeout the connect timeout, {@code null} for {@link #DEFAULT_CONNECT_TIMEOUT}
     * @param readTimeout    the read timeout, {@code null} for {@link #DEFAULT_READ_TIMEOUT}
     * @param maxResponseBytes the limit of the response, {@code null} for {@link #DEFAULT_MAX_RESPONSE_BYTES}
     * @return the request
     * @throws SchemaDownloadException when a setting is invalid
     */
    public static SchemaDownloadRequest of(String endpoint, Map<String, String> headers, Duration connectTimeout, Duration readTimeout,
                                           Long maxResponseBytes) {
        if (endpoint == null || endpoint.isBlank()) {
            throw new SchemaDownloadException("The endpoint is not set. Set it to the URL of the GraphQL endpoint.");
        }
        URI uri;
        try {
            uri = new URI(endpoint.strip());
        } catch (URISyntaxException e) {
            // the message of the exception holds the text, which can hold a token in its query
            throw new SchemaDownloadException("The endpoint is not a valid URL: " + e.getReason() + " at index " + e.getIndex() + ".");
        }
        return new SchemaDownloadRequest(uri, headers, connectTimeout, readTimeout, maxResponseBytes);
    }

    /**
     * The endpoint as the messages, the logs and {@link #toString()} show it: scheme, host and port, followed by {@value #PATH_NOT_SHOWN}.
     * The user info, the path, the query and the fragment are never shown, because each can hold a credential (a capability URL has a
     * token in its path).
     *
     * @param endpoint the endpoint
     * @return the text
     */
    static String display(URI endpoint) {
        StringBuilder text = new StringBuilder();
        if (endpoint.getScheme() != null) {
            text.append(endpoint.getScheme()).append("://");
        }
        if (endpoint.getHost() != null) {
            text.append(endpoint.getHost());
        }
        if (endpoint.getPort() >= 0) {
            text.append(':').append(endpoint.getPort());
        }
        return text.append(PATH_NOT_SHOWN).toString();
    }

    private static Duration positive(String name, Duration value, Duration fallback) {
        if (value == null) {
            return fallback;
        }
        if (value.isZero() || value.isNegative()) {
            throw new SchemaDownloadException("The " + name + " must be positive, but it is " + value + ".");
        }
        if (value.compareTo(MAX_TIMEOUT) > 0) {
            throw new SchemaDownloadException("The " + name + " must be at most " + MAX_TIMEOUT + ", but it is " + value + ".");
        }
        return value;
    }

    private static long positive(String name, Long value) {
        if (value == null) {
            return DEFAULT_MAX_RESPONSE_BYTES;
        }
        if (value <= 0) {
            throw new SchemaDownloadException("The " + name + " must be positive, but it is " + value + ".");
        }
        if (value > MAX_RESPONSE_BYTES) {
            throw new SchemaDownloadException("The " + name + " must be at most " + MAX_RESPONSE_BYTES + ", but it is " + value + ".");
        }
        return value;
    }

    @Override
    public String toString() {
        return "SchemaDownloadRequest[endpoint=" + display(endpoint) + ", headers=" + headers.keySet()
                + ", connectTimeout=" + connectTimeout + ", readTimeout=" + readTimeout + ", maxResponseBytes=" + maxResponseBytes + "]";
    }
}
