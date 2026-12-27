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
package io.micronaut.graphql.tools.client;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * A {@link GraphQLHttpClient} with a cookie session. It stores the cookies that the responses of its calls set, sends them on its
 * next calls, and sends its headers on every call. Start one with {@link GraphQLHttpClient#newSession()}.
 *
 * <p>The session belongs to the code that started it, and that code decides how long it lives. Two sessions of one client share
 * nothing, and the client itself never keeps a cookie. A cookie is sent to the client id of the session only: its {@code Domain} is
 * ignored and never rewritten. A cookie is matched by name and path, replaced by a response that sets the same name and path, removed
 * by one that expires it ({@code Max-Age} of zero or less, or an {@code Expires} in the past), and dropped once its expiry has
 * passed. A cookie is sent when its path is a prefix of the path of the endpoint, by the rules of RFC 6265.</p>
 *
 * <p>A session can start with cookies that the caller gives, see {@link GraphQLHttpClient#newSession(List)}. They are matched, replaced,
 * expired and sent like the cookies of a response, and no other session sees them.</p>
 *
 * <p>{@link #addCookie(Cookie)} and {@link #removeCookie(String)} change the cookies of a live session with the same rules.</p>
 *
 * <p>The headers of a session start as the headers that it was started with, and {@link #setHeader(String, String)} changes them while
 * the session lives, for example for a token that a login returned or a tenant that the user switched to. One request applies the
 * client-wide headers and customizers of the client, then the headers and the cookies of the session, then the customizer of the call, so
 * a header of the call replaces the same header of the session, and a header of the session replaces the same client-wide header.</p>
 *
 * <p>A session is thread safe. A call reads the headers and then the cookies of the session once, when its request is built (a reactive
 * call when it is subscribed to), after the client-wide headers and customizers of an HTTP call and before the customizer of the call,
 * and keeps what it read. A change that comes later reaches the next call and never one that was already sent, and the headers of a call are always one set
 * that the session had. The headers and the cookies are separate structures that are read without a lock, so a header and a cookie that
 * another thread changes at that moment are not changed as one unit: the request can carry the header from before the change and the
 * cookie from after it. {@link #newSession()} on a session starts a new, independent session of the same client, which has neither the
 * headers nor the cookies that this session gained.</p>
 *
 * @since 1.0.0
 */
public interface GraphQLSession extends GraphQLHttpClient {

    /**
     * Returns the cookies that the session holds, the expired ones left out. A cookie is sent only on a call whose endpoint path is under its path.
     *
     * @return a snapshot of the cookies
     */
    List<Cookie> getCookies();

    /**
     * Forgets every cookie of the session; the headers stay.
     */
    void clearCookies();

    /**
     * Stores a cookie that the next call sends, by the rules of every other cookie of the session. A cookie with the same name and
     * path is replaced and keeps its position, a cookie that has already expired removes the one it would replace, and the limits
     * {@code max-session-cookies} and {@code max-session-cookie-bytes} apply as they do to a seeded cookie. An empty or missing path
     * means {@code /}.
     *
     * @param cookie the cookie
     * @throws IllegalArgumentException if the cookie is {@code null}, has a name or value that a {@code Cookie} header cannot carry,
     *                                  or has a path that does not start with {@code /}; the session is unchanged
     */
    void addCookie(Cookie cookie);

    /**
     * Removes every cookie with the name, whatever its path. A name that no cookie has changes nothing.
     *
     * @param name the name
     * @throws IllegalArgumentException if the name is {@code null}, empty or has a character that a cookie name cannot have
     */
    void removeCookie(String name);

    /**
     * Removes the cookie with the name and the path. A cookie that is not there changes nothing, and the cookies of the same name
     * with another path stay. An empty or missing path means {@code /}.
     *
     * @param name the name
     * @param path the path of the cookie
     * @throws IllegalArgumentException if the name is {@code null}, empty or has a character that a cookie name cannot have
     */
    void removeCookie(String name, @Nullable String path);

    /**
     * Sets a header that the next calls of the session send, replacing the header of the same name, whatever the case of the names, or
     * removes it. A call that was already sent keeps the headers that it was sent with. The rules are those of the client-wide
     * {@code header(...)} of {@link GraphQLHttpClient.Builder}: the name is an HTTP token, and the value is ISO-8859-1 text without a
     * control character (a horizontal tab is allowed). {@code Content-Type} and {@code Cookie} are refused: the client sets the content
     * type, and the cookies of a session are {@link #addCookie(Cookie)} and the cookies that its responses set.
     *
     * @param name  the name of the header
     * @param value the value, or {@code null} to remove the header; removing a header that the session does not have changes nothing
     * @throws IllegalArgumentException if the name or the value breaks the rules above (the name is checked when the value is
     *                                  {@code null} too); the session is unchanged
     * @throws UnsupportedOperationException if this session predates this method
     * @since 2.0.0
     */
    default void setHeader(String name, @Nullable String value) {
        throw new UnsupportedOperationException(getClass().getName() + " does not support setHeader");
    }

    /**
     * Returns the headers that the next call of the session sends: the headers that the session was started with, changed by
     * {@link #setHeader(String, String)}, in the order in which they were first set: a header that is replaced keeps its place. The
     * client-wide headers of the client and the cookies are not in it.
     *
     * @return a snapshot of the headers, which does not change and cannot be modified
     * @throws UnsupportedOperationException if this session predates this method
     * @since 2.0.0
     */
    default Map<String, String> getHeaders() {
        throw new UnsupportedOperationException(getClass().getName() + " does not support getHeaders");
    }

    /**
     * Returns the value of the {@code Cookie} header that a call to the endpoint of the session sends now: the cookies that the session
     * holds, matched to the path of the endpoint, sorted as the call sorts them (the longest path first, a cookie that was stored earlier
     * before a later one of the same path), with the expired cookies left out. It is computed by the code that a call runs, so the two
     * cannot differ. A session sends cookies to the one endpoint of its client and keeps no {@code Domain} or {@code Secure} attribute, so
     * the match is by path and expiry.
     *
     * @return the header value, or {@code null} when no cookie matches and a call sends no {@code Cookie} header
     * @throws UnsupportedOperationException if this session predates this method
     * @since 2.0.0
     */
    default @Nullable String cookieHeader() {
        throw new UnsupportedOperationException(getClass().getName() + " does not support cookieHeader");
    }

    /**
     * Returns a client of subscriptions whose WebSocket handshake carries this session: the headers of the session, and the cookies that
     * match the path of the handshake, as the session has them when the subscription starts. The headers and the cookies are read for each
     * subscription, so one client follows the changes of the session, and a connection that is already open keeps the handshake that
     * opened it. A customizer that a subscription passes runs after the session and wins. The cookies are matched against the path of the
     * WebSocket endpoint, which is {@code webSocketEndpoint} of {@code @GraphQLClient}, else {@code endpoint}, under the base path of the
     * service, so a cookie whose path covers the HTTP endpoint only is not sent to another WebSocket endpoint, as RFC 6265 says. As for
     * {@link #cookieHeader()}, a {@code Domain} or {@code Secure} attribute is not interpreted on the handshake. A {@code Set-Cookie} header
     * of the handshake response is not stored: only the responses of the calls of the session set its cookies.
     *
     * <p>Each call creates a new client, which follows the later changes of the session as every client of it does, so the returned client
     * can be kept and used for many subscriptions.</p>
     *
     * <p>The subscription protocol, the acknowledgement timeout and the limits are those of {@link GraphQLWebSocketClient}.</p>
     *
     * @return a client of subscriptions bound to this session
     * @throws IllegalStateException if this client has no WebSocket transport: only a session of a client that the container creates
     *                               ({@code @GraphQLClient}), with the Micronaut WebSocket client and the Netty HTTP client on the class
     *                               path, has one
     * @throws UnsupportedOperationException if this session predates this method
     * @since 2.0.0
     */
    default GraphQLWebSocketClient webSocket() {
        throw new UnsupportedOperationException(getClass().getName() + " does not support webSocket");
    }

    /**
     * A cookie that a session keeps.
     *
     * @param name    the name
     * @param value   the value
     * @param path    the path that a request path must be under, {@code /} when the response gave none; {@code null} or empty in a
     *                cookie of your own means {@code /}, which the copy that a session stores has
     * @param expires the instant after which the cookie is dropped, or {@code null} for a cookie that lasts as long as the session
     */
    record Cookie(String name, String value, @Nullable String path, @Nullable Instant expires) {

        /**
         * Creates a cookie for the whole endpoint that lasts as long as the session.
         *
         * @param name  the name
         * @param value the value
         * @return the cookie, with the path {@code /} and no expiry
         */
        public static Cookie of(String name, String value) {
            return new Cookie(name, value, "/", null);
        }

        /**
         * Creates a cookie for a path that lasts as long as the session.
         *
         * @param name  the name
         * @param value the value
         * @param path  the path that a request path must be under, or {@code null} for {@code /}
         * @return the cookie, with no expiry
         */
        public static Cookie of(String name, String value, @Nullable String path) {
            return new Cookie(name, value, path, null);
        }

        /**
         * Returns a copy of this cookie that is dropped once the instant has passed.
         *
         * @param instant the instant after which the cookie is dropped
         * @return the copy
         */
        public Cookie expiringAt(Instant instant) {
            return new Cookie(name, value, path, instant);
        }
    }
}
