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
package io.micronaut.graphql.tools.scalars.internal.time;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;

import java.time.ZoneId;

/**
 * The module-wide settings that select the wire of the date and time scalars: whether the graphql-java-datetime wire is the default of
 * the scalars that have it, and the zone conversion that such a scalar applies.
 *
 * @param graphqlJavaDatetime whether a scalar without a {@code format} reads and writes the graphql-java-datetime wire
 * @param zoneConversion      whether a scalar of that wire converts between the zone and UTC
 * @param zone                the zone of the conversion, or {@code null} for the default zone of the JVM at the time of the conversion
 */
@Internal
public record WireProfile(boolean graphqlJavaDatetime, boolean zoneConversion, @Nullable ZoneId zone) {

    /** The ISO wire of the module, with no conversion. */
    public static final WireProfile NONE = new WireProfile(false, false, null);

    /**
     * @return the zone to convert to and from
     */
    ZoneId resolvedZone() {
        return zone != null ? zone : ZoneId.systemDefault();
    }
}
