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

import io.micronaut.context.annotation.ConfigurationProperties;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.Internal;

import java.time.Duration;

/**
 * The configuration of the client, under {@value #PREFIX}.
 */
@Internal
@ConfigurationProperties(GraphQLClientConfiguration.PREFIX)
public class GraphQLClientConfiguration {

    /** The prefix of the keys of the client. */
    public static final String PREFIX = "micronaut.graphql.tools.client";

    /** The prefix of the keys of the subscriptions. */
    public static final String SUBSCRIPTIONS_PREFIX = PREFIX + "." + Subscriptions.NAME;

    private VersionCheck versionCheck = VersionCheck.WARN;
    private int maxSessionCookies = CookieJar.Limits.DEFAULT.count();
    private int maxSessionCookieBytes = CookieJar.Limits.DEFAULT.bytes();

    /**
     * @return what the startup does when the version of the generator that wrote the code differs from the version of the client
     */
    public VersionCheck getVersionCheck() {
        return versionCheck;
    }

    /**
     * Sets what the startup does when the version of the generator that wrote the code differs from the version of the client.
     * Default: {@code WARN}.
     *
     * @param versionCheck {@code OFF} to skip the check, {@code WARN} to log it once, {@code FAIL} to stop the startup
     */
    public void setVersionCheck(VersionCheck versionCheck) {
        this.versionCheck = versionCheck;
    }

    /**
     * @return the maximum number of cookies per session
     */
    public int getMaxSessionCookies() {
        return maxSessionCookies;
    }

    /**
     * Sets the maximum number of cookies per session.
     *
     * @param maxSessionCookies the positive cookie count limit
     */
    public void setMaxSessionCookies(int maxSessionCookies) {
        this.maxSessionCookies = positive("max-session-cookies", maxSessionCookies);
    }

    /**
     * @return the maximum combined UTF-8 byte length of a cookie's name, value and path
     */
    public int getMaxSessionCookieBytes() {
        return maxSessionCookieBytes;
    }

    /**
     * Sets the maximum size of a session cookie.
     *
     * @param maxSessionCookieBytes the positive limit in UTF-8 bytes
     */
    public void setMaxSessionCookieBytes(int maxSessionCookieBytes) {
        this.maxSessionCookieBytes = positive("max-session-cookie-bytes", maxSessionCookieBytes);
    }

    final CookieJar.Limits sessionCookieLimits() {
        return new CookieJar.Limits(maxSessionCookies, maxSessionCookieBytes);
    }

    private static int positive(String property, int value) {
        if (value <= 0) {
            throw new ConfigurationException(PREFIX + "." + property + " must be positive: " + value);
        }
        return value;
    }

    private static int positiveSubscription(String property, int value) {
        if (value <= 0) {
            throw new ConfigurationException(SUBSCRIPTIONS_PREFIX + "." + property + " must be positive: " + value);
        }
        return value;
    }

    /**
     * The configuration of the subscriptions, under {@value #SUBSCRIPTIONS_PREFIX}.
     */
    @Internal
    @ConfigurationProperties(Subscriptions.NAME)
    public static class Subscriptions {

        /** The name of this group of keys under {@link GraphQLClientConfiguration#PREFIX}. */
        public static final String NAME = "subscriptions";

        /** The default of {@link #getConnectionAckTimeout()}. */
        public static final Duration DEFAULT_CONNECTION_ACK_TIMEOUT = Duration.ofSeconds(10);

        /** The default of {@link #getMaxPendingResults()}. */
        public static final int DEFAULT_MAX_PENDING_RESULTS = 64;

        private Duration connectionAckTimeout = DEFAULT_CONNECTION_ACK_TIMEOUT;
        private int maxPendingResults = DEFAULT_MAX_PENDING_RESULTS;

        /**
         * @return how long a subscription waits for its WebSocket handshake, and then for {@code connection_ack} after it sent
         * {@code connection_init}
         */
        public Duration getConnectionAckTimeout() {
            return connectionAckTimeout;
        }

        /**
         * Sets how long a subscription waits for its WebSocket handshake to complete, and then for {@code connection_ack} after it sent
         * {@code connection_init}; when either wait passes, the subscription fails with a {@code GraphQLConnectionTimeoutException}.
         * Default: 10 seconds.
         *
         * @param connectionAckTimeout the timeout, positive
         */
        public void setConnectionAckTimeout(Duration connectionAckTimeout) {
            this.connectionAckTimeout = connectionAckTimeout;
        }

        /**
         * @return the maximum number of subscription results waiting for delivery
         */
        public int getMaxPendingResults() {
            return maxPendingResults;
        }

        /**
         * Sets the maximum number of subscription results waiting for delivery. If the queue is already at this limit when a new result
         * arrives, the subscription fails even when demand is outstanding. Default: 64.
         *
         * @param maxPendingResults the positive result count limit
         */
        public void setMaxPendingResults(int maxPendingResults) {
            this.maxPendingResults = positiveSubscription("max-pending-results", maxPendingResults);
        }
    }

    /**
     * What the startup does with a generator version that is not the one of the client.
     */
    public enum VersionCheck {
        /** Does not read the version file. */
        OFF,
        /** Logs the difference once. */
        WARN,
        /** Stops the startup with a message that names both versions. */
        FAIL
    }
}
