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
package io.micronaut.graphql.tools.maven;

import io.micronaut.graphql.tools.codegen.download.SchemaDownload;
import io.micronaut.graphql.tools.codegen.download.SchemaDownloadException;
import io.micronaut.graphql.tools.codegen.download.SchemaDownloadRequest;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Map;

/**
 * The {@code download-schema} goal: posts the standard introspection query to a GraphQL endpoint and writes the schema as SDL to a
 * file that the {@code generate} goal reads like any schema file. It is not bound to a phase, so a build reads the network only when
 * the goal is run on purpose, or bound to a phase by the project. The file is written only when its content differs, and a failed
 * download leaves the previous file. Header values are never logged by the goal; Maven's own debug output ({@code -X}) prints the
 * configuration of every goal, so it is not safe for a secret header.
 */
@Mojo(name = "download-schema", requiresOnline = true, threadSafe = true)
public final class DownloadSchemaMojo extends AbstractMojo {

    private static final String PROPERTY = "micronaut.graphql.tools.schema.download.";

    /** Skips the goal. */
    @Parameter(property = PROPERTY + "skip", defaultValue = "false")
    private boolean skip;

    /**
     * The URL of the GraphQL endpoint, {@code http} or {@code https}, without user info. Required. Its path and query are sent and never
     * shown: a message names the endpoint as its origin followed by {@code (path not shown)}.
     */
    @Parameter(property = PROPERTY + "endpoint")
    private String endpoint;

    /**
     * The headers to send, by name, for example {@code Authorization}. A value can use a Maven expression such as {@code ${env.API_TOKEN}}
     * to read a secret from the environment of the build.
     */
    @Parameter
    private Map<String, String> headers;

    /** The file that receives the SDL; its directories are created. */
    @Parameter(property = PROPERTY + "output.file", defaultValue = "${project.basedir}/src/main/resources/graphql/remote-schema.graphqls")
    private File outputFile;

    /** The longest time to wait for the connection, an ISO-8601 duration such as {@code PT10S}. */
    @Parameter(property = PROPERTY + "connect.timeout", defaultValue = "PT10S")
    private String connectTimeout;

    /**
     * The longest time to wait for the answer of the server, an ISO-8601 duration such as {@code PT30S}, from the request to the last
     * byte of the response; the connection and the answer together are cut off after the sum of the two timeouts.
     */
    @Parameter(property = PROPERTY + "read.timeout", defaultValue = "PT30S")
    private String readTimeout;

    /**
     * The most bytes of the response of the server that are read, a whole number such as {@code 16777216}; a longer response fails the
     * goal before it is parsed. The default is 16 MiB, which holds the introspection result of a schema of about 800 types of 25 fields
     * each, with arguments and descriptions. The largest value is 256 MiB (268435456). The response is parsed as JSON with a limit of
     * one value per 8 bytes of this setting as well.
     */
    @Parameter(property = PROPERTY + "max.response.bytes", defaultValue = "16777216")
    private String maxResponseBytes;

    @Override
    public void execute() throws MojoExecutionException {
        if (skip) {
            getLog().info("GraphQL schema download is skipped.");
            return;
        }
        Path file = outputFile.toPath();
        byte[] before = read(file);
        try {
            SchemaDownloadRequest request = SchemaDownloadRequest.of(endpoint, headers, duration("connectTimeout", connectTimeout),
                    duration("readTimeout", readTimeout), bytes("maxResponseBytes", maxResponseBytes));
            SchemaDownload.download(request, file);
        } catch (SchemaDownloadException e) {
            // no cause: a stack trace (mvn -e) prints the message of a cause, and only the message of the exception has had the secrets removed
            throw new MojoExecutionException(e.getMessage());
        }
        if (Arrays.equals(before, read(file))) {
            getLog().info("The GraphQL schema in " + file + " is unchanged.");
        } else {
            getLog().info("Downloaded the GraphQL schema to " + file + ".");
        }
    }

    private static Duration duration(String name, String text) throws MojoExecutionException {
        try {
            return Duration.parse(text.strip());
        } catch (DateTimeParseException e) {
            throw new MojoExecutionException("The parameter " + name + " is '" + text + "', which is not an ISO-8601 duration such as PT10S.", e);
        }
    }

    private static Long bytes(String name, String text) throws MojoExecutionException {
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException e) {
            throw new MojoExecutionException("The parameter " + name + " is '" + text + "', which is not a whole number of bytes such as 16777216.", e);
        }
    }

    private static byte[] read(Path file) throws MojoExecutionException {
        try {
            return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        } catch (IOException e) {
            throw new MojoExecutionException("Cannot read " + file, e);
        }
    }
}
