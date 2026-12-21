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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code download-schema} goal with the real {@code mvn}: run by its execution id it writes the SDL of a local endpoint into the
 * schema directory of the client execution, the {@code generate} goal reads it, a build that does not name the goal never asks the
 * server, an offline build refuses the goal, and a failed download fails the build without the header value.
 */
class MavenPluginDownloadSampleTest {

    private static final String SAMPLE = "maven-plugin-download";
    private static final String SCHEMA = "src/main/graphql/remote/remote-schema.graphqls";
    private static final String GENERATED = "target/generated-sources/graphql-tools/java/example/remote/";
    private static final String TOKEN = "sample-token-8d4e";
    private static final String DOWNLOAD = "graphql-tools:download-schema@download";

    private static MavenSample.Result download(MavenSample sample, IntrospectionServer server, String... goals) {
        String[] arguments = new String[goals.length + 2];
        arguments[0] = "-Dschema.endpoint=" + server.url();
        arguments[1] = "-Dschema.token=" + TOKEN;
        System.arraycopy(goals, 0, arguments, 2, goals.length);
        return sample.run(arguments);
    }

    @Test
    void theGoalWritesTheSchemaAndTheGenerateGoalReadsIt() {
        try (IntrospectionServer server = new IntrospectionServer()) {
            MavenSample sample = MavenSample.copyOf(SAMPLE, "download");

            MavenSample.Result withoutDownload = sample.run("generate-sources");
            assertNotEquals(0, withoutDownload.exitCode(), withoutDownload.output());
            assertTrue(server.requests().isEmpty(), "a build that does not name the goal asks no server");

            MavenSample.Result downloaded = download(sample, server, DOWNLOAD);

            assertEquals(0, downloaded.exitCode(), downloaded.output());
            String sdl = Files.read(sample.file(SCHEMA));
            assertTrue(sdl.contains("type Book {\n  author: Author\n  id: ID!\n  title: String!\n}"), sdl);
            assertEquals(1, server.requests().size());
            assertEquals("Bearer " + TOKEN, server.requests().get(0).get("authorization"));
            assertFalse(downloaded.output().contains(TOKEN), "no output shows the header value:\n" + downloaded.output());
            assertTrue(downloaded.output().contains("Downloaded the GraphQL schema to"), downloaded.output());

            MavenSample.Result again = download(sample, server, DOWNLOAD);
            assertEquals(0, again.exitCode(), again.output());
            assertTrue(again.output().contains("is unchanged."), again.output());

            MavenSample.Result generated = sample.run("generate-sources");
            assertEquals(0, generated.exitCode(), generated.output());
            assertTrue(java.nio.file.Files.isDirectory(sample.file(GENERATED)), "the client of the downloaded schema was generated:\n" + generated.output());
            assertEquals(2, server.requests().size(), "the build of the generated sources is offline");
            Report.record("maven-plugin-download writes the SDL of a local endpoint, generates the client from it, and a build without the goal asks no server");
        }
    }

    @Test
    void aFailedDownloadFailsTheBuildAndShowsNoHeaderValue() {
        try (IntrospectionServer server = new IntrospectionServer()) {
            server.answer(500, "upstream exploded");
            MavenSample sample = MavenSample.copyOf(SAMPLE, "failure");

            MavenSample.Result failed = download(sample, server, DOWNLOAD);

            assertNotEquals(0, failed.exitCode(), failed.output());
            assertTrue(failed.output().contains("answered with HTTP status 500 (content type application/json; the response body is omitted because the request carried credentials)"), failed.output());
            assertFalse(failed.output().contains("upstream exploded"), failed.output());
            assertFalse(failed.output().contains(TOKEN), failed.output());
            assertFalse(java.nio.file.Files.exists(sample.file(SCHEMA)));
        }
    }

    @Test
    void anOfflineBuildRefusesTheGoal() {
        try (IntrospectionServer server = new IntrospectionServer()) {
            MavenSample sample = MavenSample.copyOf(SAMPLE, "offline");
            assertEquals(0, download(sample, server, DOWNLOAD).exitCode());
            server.requests().clear();

            MavenSample.Result offline = download(sample, server, "--offline", DOWNLOAD);

            assertNotEquals(0, offline.exitCode(), offline.output());
            assertTrue(offline.output().contains("offline"), offline.output());
            assertTrue(server.requests().isEmpty(), "an offline build asks no server");
        }
    }
}
