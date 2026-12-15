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
package io.micronaut.graphql.tools.buildtools;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An application on a Micronaut platform that manages an older core than the library requires (#1630). The platform of the sample is
 * {@code micronaut-platform} 5.2.10, which manages core 5.2.30, and the library requires core 5.3.0 or newer. The library raises
 * {@code micronaut-inject} and {@code micronaut-websocket} by what it requires, and the published constraints raise the other core
 * modules with them. Without the constraints Gradle leaves {@code micronaut-http-server}, {@code micronaut-router} and the others
 * at 5.2.30, and every GET route answers 500 with a NullPointerException in {@code RequestLifecycle.fulfillArguments}.
 */
class CoreAlignmentApplicationTest {

    private static final String SAMPLE = "core-alignment-app";
    private static final Pattern RESOLVED = Pattern.compile("^RESOLVED (\\S+):(\\S+):(\\S+)$", Pattern.MULTILINE);
    private static final Set<String> SERVER_MODULES = Set.of("micronaut-inject", "micronaut-http-server", "micronaut-http-server-netty",
            "micronaut-router", "micronaut-http-netty", "micronaut-websocket");

    @Test
    void everyCoreModuleResolvesToOneVersionAtTheFloorOrNewer() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "resolve");

        BuildResult built = sample.build(":resolvedVersions");

        Set<String> versions = new TreeSet<>();
        Set<String> modules = new TreeSet<>();
        Matcher resolved = RESOLVED.matcher(built.getOutput());
        while (resolved.find()) {
            if (resolved.group(1).equals("io.micronaut") && !resolved.group(2).endsWith("-bom")) {
                versions.add(resolved.group(3));
                modules.add(resolved.group(2));
            }
        }
        assertTrue(modules.containsAll(SERVER_MODULES), "the application resolved the server modules " + SERVER_MODULES + ": " + modules);
        assertEquals(1, versions.size(), "the core modules " + modules + " resolve to one version: " + built.getOutput());
        String version = versions.iterator().next();
        assertTrue(compare(version, Environment.MICRONAUT_CORE_FLOOR) >= 0, "the core version " + version + " is the floor "
                + Environment.MICRONAUT_CORE_FLOOR + " or newer");
        Report.record("an application on the " + Environment.MICRONAUT_PLATFORM + " platform gets one core version (" + version + ") for "
                + modules.size() + " core modules after adding the library");
    }

    @Test
    void theApplicationStartsAndAnswersAGetRoute() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "start");

        BuildResult built = sample.build(":startAndGet");

        String output = built.getOutput();
        assertTrue(output.contains("RESPONSE GET /hello 200 hello"), "a controller route answers 200:\n" + output);
        assertTrue(output.contains("RESPONSE GET /graphql 200 {\"data\":{\"ping\":\"pong\"}}"), "the GraphQL endpoint answers a GET:\n" + output);
        assertTrue(output.contains("RESPONSE POST /graphql 200 {\"data\":{\"ping\":\"pong\"}}"), "the GraphQL endpoint answers a POST:\n" + output);
        Report.record("an application on the " + Environment.MICRONAUT_PLATFORM + " platform with the library starts and answers a GET route");
    }

    /** Compares dotted numeric versions, for example 5.3.1 and 5.3.0. */
    private static int compare(String left, String right) {
        String[] a = left.split("\\.");
        String[] b = right.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? Integer.parseInt(a[i]) : 0;
            int y = i < b.length ? Integer.parseInt(b[i]) : 0;
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        return 0;
    }
}
