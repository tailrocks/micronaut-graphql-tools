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

import io.micronaut.context.annotation.ConfigurationProperties;
import io.micronaut.context.env.Environment;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.util.Toggleable;
import jakarta.inject.Inject;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The configuration of the standard scalars, under {@value #PREFIX}. {@code enabled} switches the whole module; {@code compatibility},
 * {@code zone-conversion-enabled} and {@code zone} select and tune the wire profile of the date and time scalars, see
 * {@link ScalarCompatibility}; each scalar is configured under its id, see {@link ScalarConfiguration}. A key under the prefix that
 * is neither one of those nor the id of a {@link StandardScalar}, and a key under the id of a scalar that is not one of its
 * properties, fails the startup.
 *
 * @since 1.0.0
 */
@ConfigurationProperties(ScalarsConfiguration.PREFIX)
public class ScalarsConfiguration implements Toggleable {

    /** The prefix of the keys of this module. */
    public static final String PREFIX = "micronaut.graphql.tools.scalars";

    /** The key that switches the whole module. */
    public static final String ENABLED_CONFIG = PREFIX + ".enabled";

    /** The default of {@link #isEnabled()}. */
    public static final boolean DEFAULT_ENABLED = true;

    private static final String ENABLED_KEY = "enabled";
    private static final List<String> SCALAR_KEYS = List.of(ENABLED_KEY, "name", "format");
    // the keys of the module that stand beside the ids of the scalars
    private static final List<String> MODULE_KEYS = List.of(ENABLED_KEY, "compatibility", "zone-conversion-enabled", "zone");

    private boolean enabled = DEFAULT_ENABLED;
    private ScalarCompatibility compatibility = ScalarCompatibility.NONE;
    private boolean zoneConversionEnabled;
    private ZoneId zone;
    // final, so that the configuration metadata does not list it as a key (a mutable field would be)
    private final Map<String, ScalarConfiguration> scalars = new LinkedHashMap<>();

    /**
     * @return whether the module registers its scalars; when {@code false} it registers none
     */
    @Override
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Sets whether the module registers its scalars. Default: {@code true}.
     *
     * @param enabled {@code false} to register no scalar
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * @return the wire profile of the date and time scalars; {@link ScalarCompatibility#NONE} by default
     */
    @NonNull
    public ScalarCompatibility getCompatibility() {
        return compatibility;
    }

    /**
     * Sets the wire profile of the date and time scalars. {@code graphql-java-datetime} gives {@code LocalDate},
     * {@code LocalDateTime}, {@code LocalTime}, {@code OffsetDateTime}, {@code YearMonth} and {@code Duration} the wire of
     * graphql-java-datetime 6.0.0. The {@code format} of a scalar overrides it. Default: {@code none}.
     *
     * @param compatibility the profile
     */
    public void setCompatibility(@NonNull ScalarCompatibility compatibility) {
        this.compatibility = compatibility;
    }

    /**
     * @return whether the scalars of a compatibility wire convert between the zone and UTC; {@code false} by default
     */
    public boolean isZoneConversionEnabled() {
        return zoneConversionEnabled;
    }

    /**
     * Sets whether a scalar of a compatibility wire converts a {@code LocalDateTime} from the zone to UTC on write and from UTC to the
     * zone on read, and a {@code LocalDate} from UTC to the zone on read, as graphql-java-datetime does. The scalars of the default
     * ISO wire never convert. Default: {@code false}.
     *
     * @param zoneConversionEnabled {@code true} to convert
     */
    public void setZoneConversionEnabled(boolean zoneConversionEnabled) {
        this.zoneConversionEnabled = zoneConversionEnabled;
    }

    /**
     * @return the zone of the conversion, or {@code null} for the default zone of the JVM, which is read at each conversion
     */
    @Nullable
    public ZoneId getZone() {
        return zone;
    }

    /**
     * Sets the zone that {@code zone-conversion-enabled} converts to and from. Default: the default zone of the JVM.
     *
     * @param zone the zone, a region such as {@code Europe/Paris} or an offset such as {@code +02:00}
     */
    public void setZone(@NonNull ZoneId zone) {
        this.zone = zone;
    }

    /**
     * @return the configuration of the scalars that have a key, by {@link StandardScalar#getId()}
     */
    @NonNull
    public Map<String, ScalarConfiguration> getScalars() {
        return Collections.unmodifiableMap(scalars);
    }

    /**
     * Receives the scalars that the application configures. The entries named {@code enabled}, {@code compatibility},
     * {@code zone-conversion-enabled} and {@code zone} are keys of the module and are skipped; any other key that is not the id of a
     * {@link StandardScalar} fails the startup with a message that lists the valid ids.
     * A key under the id of a scalar that is not {@code enabled}, {@code name} or {@code format}, a misspelling such as
     * {@code local-date.nmae}, fails the startup with a message that names the whole key and lists those three.
     *
     * @param configured  the configuration of each scalar that has a key
     * @param environment the environment that holds the keys
     */
    @Inject
    void setScalars(Collection<ScalarConfiguration> configured, Environment environment) {
        rejectUnknownZone(environment);
        Map<String, ScalarConfiguration> byId = new LinkedHashMap<>();
        for (ScalarConfiguration scalar : configured) {
            if (scalar.isKnown()) {
                rejectUnknownKeys(scalar, environment);
                byId.put(scalar.getId(), scalar);
            } else if (scalar.wasConfigured() || !MODULE_KEYS.contains(scalar.getId())) {
                throw new ConfigurationException("The key " + PREFIX + "." + scalar.getId() + " is not a standard scalar. The valid ids are: "
                        + Arrays.stream(StandardScalar.values()).map(StandardScalar::getId).collect(Collectors.joining(", ")) + ". The other keys of the module are "
                        + String.join(", ", MODULE_KEYS) + ".");
            }
        }
        this.scalars.clear();
        this.scalars.putAll(byId);
    }

    // Micronaut 5 skips a property whose text does not convert to the type of its setter, so a zone that does not exist is read from the text
    private static void rejectUnknownZone(Environment environment) {
        String key = PREFIX + ".zone";
        String text = environment.getProperty(key, String.class).orElse(null);
        if (text == null) {
            return;
        }
        try {
            ZoneId.of(text);
        } catch (DateTimeException e) {
            throw new ConfigurationException("The value '" + text + "' of " + key + " is not a time zone: use a region such as Europe/Paris, "
                    + "an offset such as +02:00 or UTC.", e);
        }
    }

    private static void rejectUnknownKeys(ScalarConfiguration scalar, Environment environment) {
        String prefix = PREFIX + "." + scalar.getId();
        for (String key : environment.getPropertyEntries(prefix)) {
            if (!SCALAR_KEYS.contains(key)) {
                throw new ConfigurationException("The key " + prefix + "." + key + " is not a property of the scalar " + scalar.getId()
                        + ". The valid properties are: " + String.join(", ", SCALAR_KEYS) + ".");
            }
        }
    }

    /**
     * @param scalar a scalar
     * @return its configuration, or {@code null} when the application configures nothing for it
     */
    @Nullable
    public ScalarConfiguration get(@NonNull StandardScalar scalar) {
        return scalars.get(scalar.getId());
    }

}
