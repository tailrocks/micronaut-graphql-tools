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
package io.micronaut.graphql.tools.internal.http;

import io.micronaut.configuration.graphql.RequiresGraphQL;
import io.micronaut.context.annotation.Context;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.http.server.HttpServerConfiguration;

import java.time.Duration;

/** {@code http.check-idle-timeout}: the server must not close a connection before its operation times out. */
@Internal
@Context
@RequiresGraphQL
@Requires(beans = HttpServerConfiguration.class)
@Requires(bean = GraphQLToolsConfiguration.HttpConfiguration.class, beanProperty = "checkIdleTimeout", value = "true")
final class IdleTimeoutCheck {

    IdleTimeoutCheck(HttpServerConfiguration server, GraphQLToolsConfiguration configuration) {
        Duration limit = configuration.getExecution().getTimeout();
        Duration idle = server.getIdleTimeout();
        // the server counts whole seconds, and none at all for zero or less
        if (limit == null || idle == null || idle.isNegative() || idle.toSeconds() == 0) {
            return;
        }
        if (Duration.ofSeconds(idle.toSeconds()).compareTo(limit) <= 0) {
            throw new ConfigurationException("micronaut.server.idle-timeout is " + idle + ", not above "
                    + GraphQLToolsConfiguration.PREFIX + ".execution.timeout, " + limit
                    + ": the server would close the connection of an operation that still runs, without an answer.");
        }
    }
}
