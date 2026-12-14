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
package io.micronaut.graphql.tools.internal.ws;

import io.micronaut.configuration.graphql.GraphQLConfiguration;
import io.micronaut.context.annotation.ConfigurationProperties;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.util.Toggleable;

import java.time.Duration;

/**
 * The settings of the deprecated Apollo {@code graphql-ws} sub-protocol, under the keys that {@code micronaut-graphql} 4 used
 * ({@code graphql.graphql-apollo-ws.*}), so that a configuration of the 1.0 line keeps working. {@code micronaut-graphql} 5 no
 * longer serves the protocol; the library does, in {@link LibraryGraphQLApolloWsHandler}.
 *
 * <p><b>Audience.</b> Internal. Not part of the API; do not import it. Key types: ApolloWsConfiguration.</p>
 */
@Internal
@ConfigurationProperties(GraphQLConfiguration.PREFIX + "." + ApolloWsConfiguration.PREFIX)
public final class ApolloWsConfiguration implements Toggleable {

    static final String PREFIX = "graphql-apollo-ws";
    static final String ENABLED_CONFIG = GraphQLConfiguration.PREFIX + "." + PREFIX + ".enabled";
    static final String PATH_CONFIG = GraphQLConfiguration.PREFIX + "." + PREFIX + ".path";
    static final String DEFAULT_PATH = "/graphql-ws";
    static final String KEEP_ALIVE_ENABLED_CONFIG = GraphQLConfiguration.PREFIX + "." + PREFIX + ".keep-alive-enabled";
    static final String KEEP_ALIVE_INTERVAL_CONFIG = GraphQLConfiguration.PREFIX + "." + PREFIX + ".keep-alive-interval";
    static final String DEFAULT_KEEP_ALIVE_INTERVAL = "15s";

    private boolean enabled;
    private String path = DEFAULT_PATH;
    private boolean keepAliveEnabled = true;
    private Duration keepAliveInterval = Duration.ofSeconds(15);

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public boolean isKeepAliveEnabled() {
        return keepAliveEnabled;
    }

    public void setKeepAliveEnabled(boolean keepAliveEnabled) {
        this.keepAliveEnabled = keepAliveEnabled;
    }

    public Duration getKeepAliveInterval() {
        return keepAliveInterval;
    }

    public void setKeepAliveInterval(Duration keepAliveInterval) {
        this.keepAliveInterval = keepAliveInterval;
    }
}
