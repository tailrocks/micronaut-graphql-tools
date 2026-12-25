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

import io.micronaut.context.annotation.Context;
import io.micronaut.context.env.Environment;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.value.PropertyCatalog;

import java.util.Locale;
import java.util.Set;

/**
 * Fails the startup for a switch of a named client that is no switch: Micronaut reads any word but a few as {@code false}
 * without saying so. Creates the configuration of the subscriptions too, which the first subscription client would create
 * otherwise, so that a value that cannot be converted would fail only then. Every other setting of the client is read at
 * the start already. The client module has this check of its own because it does not depend on the server module.
 */
@Internal
@Context
final class ClientSettingsCheck {

    private static final Set<String> BOOLEANS = Set.of("true", "false", "yes", "no", "y", "n", "on", "off", "1", "0");

    ClientSettingsCheck(Environment environment, GraphQLClientConfiguration.Subscriptions subscriptions) {
        for (String name : environment.getPropertyEntries(NamedClientConfiguration.PREFIX, PropertyCatalog.RAW)) {
            String key = NamedClientConfiguration.PREFIX + "." + name + ".fail-on-error-status";
            String value = environment.getProperty(key, String.class).orElse("");
            if (!value.isBlank() && !BOOLEANS.contains(value.toLowerCase(Locale.ROOT))) {
                throw new ConfigurationException("The setting " + key + " has the value '" + value
                        + "', which is not true or false. Fix: correct the value, or remove the key.");
            }
        }
    }
}
