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
package io.micronaut.graphql.tools.internal.checks;

import io.micronaut.context.event.ApplicationEventListener;
import io.micronaut.context.event.StartupEvent;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.value.PropertyResolver;
import io.micronaut.graphql.tools.config.CheckSeverity;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.internal.manifest.GraphQLJavaVersion;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Warns at startup, or fails it, when the graphql-java on the classpath is older than the floor that this line of the library is
 * tested with (#1796): {@code micronaut.graphql.tools.checks.graphql-java-floor} is {@code warn} (the default), {@code fail} or
 * {@code ignore}. The floor is {@code GraphQLJavaFloorVersion}, which the build generates from the version of the floor test leg. The
 * check parses two versions and reads one manifest, the one of the jar that holds {@code GraphQL}, never the classpath, and it reads
 * nothing at {@code ignore}. A version that is not
 * {@code major.minor} or {@code major.minor.patch} followed by anything (a date-named build, {@code unknown}) is logged at DEBUG and
 * never fails.
 */
@Internal
@Singleton
public class GraphQLJavaFloorCheck implements ApplicationEventListener<StartupEvent> {

    /** The code of the check, the key under {@code checks}: {@value}. */
    static final String CODE = "graphql-java-floor";

    private static final Logger LOG = LoggerFactory.getLogger(GraphQLJavaFloorCheck.class);
    private static final Pattern NUMERIC = Pattern.compile("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?(?:\\D.*)?$");

    private final CheckSeverity severity;
    private final Supplier<String> running;

    @Inject
    GraphQLJavaFloorCheck(GraphQLToolsConfiguration configuration, PropertyResolver resolver) {
        this(configuration, resolver, GraphQLJavaVersion::ofOwnJar);
    }

    /**
     * @param configuration the configuration
     * @param resolver      the properties: a setting that is no severity fails the startup, as it does for the binding
     * @param running       the running graphql-java version, read only when the check is not ignored
     */
    GraphQLJavaFloorCheck(GraphQLToolsConfiguration configuration, PropertyResolver resolver, Supplier<String> running) {
        this.severity = CheckPolicy.floorSeverity(configuration, resolver);
        this.running = running;
    }

    @Override
    public void onApplicationEvent(StartupEvent event) {
        if (severity == CheckSeverity.IGNORE) {
            return;
        }
        String version = running.get();
        Comparison comparison = compare(version, GraphQLJavaFloorVersion.VALUE);
        if (comparison == Comparison.BELOW) {
            String message = "graphql-java " + version + " is older than " + GraphQLJavaFloorVersion.VALUE
                    + ", the oldest version that this release of Micronaut GraphQL Tools is tested with, so it is untested and can fail in"
                    + " ways that look unrelated; use graphql-java " + GraphQLJavaFloorVersion.VALUE + " or newer, or set "
                    + GraphQLToolsConfiguration.PREFIX + ".checks." + CODE + " to warn, fail or ignore";
            if (severity == CheckSeverity.FAIL) {
                throw new ConfigurationException(message);
            }
            LOG.warn(message);
        } else if (comparison == Comparison.UNPARSEABLE && LOG.isDebugEnabled()) {
            LOG.debug("The check {}.checks.{} skips the graphql-java version \"{}\": it is not major.minor or major.minor.patch, so it cannot be compared with the floor {}",
                    GraphQLToolsConfiguration.PREFIX, CODE, version, GraphQLJavaFloorVersion.VALUE);
        }
    }

    /**
     * @param running the running version
     * @param floor   the floor
     * @return how the numeric parts {@code major.minor.patch} of the two compare, a suffix ignored; a missing patch is {@code 0};
     *         a major version of {@code 0}, which graphql-java stamps on its nightly builds ({@code 0.0.0.<date>-<commit>}), cannot
     *         be compared
     */
    static Comparison compare(String running, String floor) {
        long[] version = parse(running);
        long[] reference = parse(floor);
        if (version == null || reference == null || version[0] == 0) {
            return Comparison.UNPARSEABLE;
        }
        for (int i = 0; i < version.length; i++) {
            if (version[i] != reference[i]) {
                return version[i] < reference[i] ? Comparison.BELOW : Comparison.NOT_BELOW;
            }
        }
        return Comparison.NOT_BELOW;
    }

    private static long[] parse(String version) {
        Matcher matcher = NUMERIC.matcher(version);
        if (!matcher.matches()) {
            return null;
        }
        try {
            return new long[] {Long.parseLong(matcher.group(1)), Long.parseLong(matcher.group(2)),
                    matcher.group(3) == null ? 0 : Long.parseLong(matcher.group(3))};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** How a running version compares with the floor. */
    enum Comparison {
        BELOW, NOT_BELOW, UNPARSEABLE
    }

}
