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
package io.micronaut.graphql.tools.scalars;

import io.micronaut.context.annotation.EachProperty;
import io.micronaut.context.annotation.Parameter;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.util.Toggleable;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * The configuration of one standard scalar, under {@code micronaut.graphql.tools.scalars.<id>}, where the id is the
 * {@link StandardScalar#getId()}.
 *
 * @since 1.0.0
 */
@EachProperty(ScalarsConfiguration.PREFIX)
public class ScalarConfiguration implements Toggleable {

    private static final Pattern NAME = Pattern.compile("[_A-Za-z][_0-9A-Za-z]*");

    private final String id;
    private final @Nullable StandardScalar scalar;
    private boolean enabled;
    private String name;
    private @Nullable String format;
    // final, so that the configuration metadata does not list it as a key (a mutable field would be)
    private final AtomicBoolean configured = new AtomicBoolean();

    /**
     * @param id the key of the scalar in the configuration
     */
    public ScalarConfiguration(@Parameter String id) {
        this.id = id;
        this.scalar = Arrays.stream(StandardScalar.values()).filter(s -> s.getId().equals(id)).findFirst().orElse(null);
        this.enabled = scalar != StandardScalar.DATE;
    }

    /**
     * @return the id of the scalar, the key under which it is configured
     */
    public String getId() {
        return id;
    }

    /**
     * Whether this entry stands for the scalar of its id, so that a key that is not an id can be told from the module's own keys.
     *
     * @return {@code true} when the id is the id of a {@link StandardScalar}
     */
    boolean isKnown() {
        return scalar != null;
    }

    /**
     * @return whether a property of this entry was set
     */
    boolean wasConfigured() {
        return configured.get();
    }

    /**
     * @return whether the scalar has a mapping
     */
    @Override
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Sets whether the scalar has a mapping. Turn a scalar off to register your own mapping with the same name. Default:
     * {@code true}, except for {@code date}, which is {@code false}: it exists for graphql-java-datetime users, so it is opt-in.
     *
     * @param enabled {@code false} to register no mapping for the scalar
     */
    public void setEnabled(boolean enabled) {
        this.configured.set(true);
        this.enabled = enabled;
    }

    /**
     * @return the name of the scalar in the schema: the configured name, or the default name of the scalar
     */
    public String getName() {
        return name != null ? name : scalar != null ? scalar.getDefaultName() : id;
    }

    /**
     * Sets the name of the scalar in the schema. It must be a GraphQL name that does not start with two underscores. Default:
     * the name in the table of the scalars page.
     *
     * @param name the name
     * @throws ConfigurationException when the name is blank or not a valid GraphQL name
     */
    public void setName(String name) {
        String key = key("name");
        if (name.isBlank()) {
            throw new ConfigurationException(key + " is empty. Remove the key to use the default.");
        }
        if (!NAME.matcher(name).matches() || name.startsWith("__")) {
            throw new ConfigurationException("The value '" + name + "' of " + key + " is not a valid GraphQL name: use letters, "
                    + "digits and underscores, not starting with a digit or with two underscores.");
        }
        this.name = name;
        this.configured.set(true);
    }

    /**
     * @return the configured wire format, or {@code null} for the default
     */
    public @Nullable String getFormat() {
        return format;
    }

    /**
     * Sets the wire format of a {@code java.time} scalar: {@code iso}, a keyword of the scalar, a {@code DateTimeFormatter} pattern or,
     * for the scalars that graphql-java-datetime has, {@code graphql-java-datetime}. Default: {@code iso}, or the profile of
     * {@code micronaut.graphql.tools.scalars.compatibility}.
     *
     * @param format the format, or {@code null} for the default
     * @throws ConfigurationException when the format is blank or the scalar has one wire format only
     */
    public void setFormat(@Nullable String format) {
        if (format == null) {
            this.format = null;
            return;
        }
        String key = key("format");
        if (format.isBlank()) {
            throw new ConfigurationException(key + " is empty. Remove the key to use the default.");
        }
        if (scalar != null && !scalar.isFormatConfigurable()) {
            throw new ConfigurationException(key + " is set, but the scalar " + id + " has one wire format and cannot be configured.");
        }
        this.format = format;
        this.configured.set(true);
    }

    private String key(String property) {
        return ScalarsConfiguration.PREFIX + "." + id + "." + property;
    }

}
