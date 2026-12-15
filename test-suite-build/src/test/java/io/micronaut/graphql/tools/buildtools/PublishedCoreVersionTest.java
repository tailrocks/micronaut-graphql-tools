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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the published modules ask of the Micronaut core line (#1505). They publish no Micronaut core BOM, as a platform dependency or as an
 * import of the POM, and each io.micronaut dependency requires the floor of the core line, not the version that this build compiles
 * against. So an application on an older core that adds the client keeps its own core versions, also those of core modules that the
 * client does not use.
 */
class PublishedCoreVersionTest {

    private static final List<String> MODULES = List.of("micronaut-graphql-tools", "micronaut-graphql-tools-binding",
            "micronaut-graphql-tools-client", "micronaut-graphql-tools-codegen", "micronaut-graphql-tools-gradle-plugin",
            "micronaut-graphql-tools-maven-plugin", "micronaut-graphql-tools-processor");
    private static final Pattern CORE_DEPENDENCY = Pattern.compile(
            "\"group\": \"io\\.micronaut\",\\s*\"module\": \"([^\"]+)\",\\s*\"version\": \\{\\s*\"requires\": \"([^\"]+)\"");
    private static final Pattern RESOLVED = Pattern.compile("^RESOLVED (\\S+):(\\S+):(\\S+)$", Pattern.MULTILINE);

    @Test
    void noPublishedModuleCarriesTheCoreBomAndEachCoreDependencyRequiresTheFloor() {
        for (String module : MODULES) {
            String metadata = Files.read(published(module, "module"));
            String pom = Files.read(published(module, "pom"));

            assertFalse(metadata.contains("micronaut-core-bom"), module + ": the Gradle module metadata has the core BOM");
            assertFalse(pom.contains("micronaut-core-bom"), module + ": the POM has the core BOM");
            Matcher core = CORE_DEPENDENCY.matcher(metadata);
            while (core.find()) {
                assertEquals(Environment.MICRONAUT_CORE_FLOOR, core.group(2),
                        module + ": io.micronaut:" + core.group(1) + " requires the floor of the core line");
            }
        }
        String client = Files.read(published("micronaut-graphql-tools-client", "module"));
        String clientPom = Files.read(published("micronaut-graphql-tools-client", "pom"));
        assertFalse(client.contains("\"org.gradle.category\": \"platform\""), "the client requires no platform");
        assertFalse(clientPom.contains("<dependencyManagement>"), "the POM of the client manages no version");
        assertTrue(CORE_DEPENDENCY.matcher(client).find(), "the client requires Micronaut core modules");
        for (String artifact : List.of("micronaut-inject", "micronaut-http-client-core")) {
            assertTrue(client.contains("\"module\": \"" + artifact + "\""), "the client requires " + artifact);
            assertTrue(clientPom.contains("<artifactId>" + artifact + "</artifactId>\n      <version>"
                    + Environment.MICRONAUT_CORE_FLOOR + "</version>"), "the POM of the client requires " + artifact + " at the floor");
        }
        Report.record("published modules " + MODULES + " have no core BOM and require io.micronaut " + Environment.MICRONAUT_CORE_FLOOR);
    }

    /**
     * The constraints keep the core modules of an application on one version (#1630): one for each core module of the BOM, at the floor, in
     * both published variants (apiElements and runtimeElements) of the server module and of the client, and none of them a dependency, a
     * platform or a third-party module. The POM carries none of them: Maven 4 may apply a dependency's dependencyManagement transitively.
     */
    @Test
    void theServerAndTheClientConstrainEveryCoreModuleToTheFloor() {
        for (String module : List.of("micronaut-graphql-tools", "micronaut-graphql-tools-client")) {
            String metadata = Files.read(published(module, "module"));
            // the constraint block of each variant: it follows the dependencies of the variant and ends at its files
            String[] blocks = metadata.split("\"dependencyConstraints\"");
            assertEquals(3, blocks.length, module + ": apiElements and runtimeElements each have dependency constraints");
            for (int variant = 1; variant < blocks.length; variant++) {
                String block = blocks[variant].split("\"files\"")[0];
                for (String core : List.of("micronaut-inject", "micronaut-http-server", "micronaut-http-server-netty", "micronaut-router",
                        "micronaut-http-netty", "micronaut-http-client-core", "micronaut-websocket")) {
                    assertTrue(Pattern.compile("\"module\":\\s*\"" + core + "\",\\s*\"version\":\\s*\\{\\s*\"requires\":\\s*\""
                            + Pattern.quote(Environment.MICRONAUT_CORE_FLOOR) + "\"").matcher(block).find(),
                            module + ": " + core + " is constrained to the floor in variant " + variant);
                }
            }
            assertFalse(metadata.contains("\"module\": \"netty-"), module + ": no third-party module is constrained");
        }
        Report.record("the server and the client constrain every io.micronaut core module to " + Environment.MICRONAUT_CORE_FLOOR);
    }

    @Test
    void aConsumerOnAnOlderCoreKeepsItsCoreVersions() {
        GradleSample sample = GradleSample.copyOf("core-floor-consumer", "resolve")
                .withArguments("-PconsumerMicronautCore=" + Environment.MICRONAUT_CORE_FLOOR);

        BuildResult built = sample.build(":resolvedVersions");

        Matcher resolved = RESOLVED.matcher(built.getOutput());
        int core = 0;
        boolean client = false;
        boolean unusedModule = false;
        while (resolved.find()) {
            String group = resolved.group(1);
            String name = resolved.group(2);
            String version = resolved.group(3);
            if (group.equals("io.micronaut")) {
                core++;
                assertEquals(Environment.MICRONAUT_CORE_FLOOR, version, group + ":" + name + " keeps the version of the consumer");
            }
            client |= name.equals("micronaut-graphql-tools-client") && version.equals(Environment.GRAPHQL_TOOLS_VERSION);
            unusedModule |= name.equals("micronaut-http-client-jdk");
        }
        assertTrue(client, "the consumer resolved the client: " + built.getOutput());
        assertTrue(unusedModule, "the consumer resolved micronaut-http-client-jdk, which the client does not use");
        assertTrue(core > 2, "the consumer resolved the core modules of the client and its own");
        Report.record("a consumer on Micronaut core " + Environment.MICRONAUT_CORE_FLOOR + " keeps it for " + core
                + " core modules after adding the client");
    }

    /** The newest file of that kind of a module in the repository: a snapshot is published under a timestamped name. */
    private static Path published(String module, String extension) {
        Path dir = Environment.REPOSITORY.resolve("io/micronaut/graphql/tools").resolve(module)
                .resolve(Environment.GRAPHQL_TOOLS_VERSION);
        try (Stream<Path> files = java.nio.file.Files.list(dir)) {
            return files.filter(file -> file.getFileName().toString().matches(Pattern.quote(module) + "-[^/]+\\." + extension))
                    .max(Comparator.comparing(file -> file.getFileName().toString()))
                    .orElseThrow(() -> new AssertionError("The repository has no ." + extension + " file of " + module + " in " + dir));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
