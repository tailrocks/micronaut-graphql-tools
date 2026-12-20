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
package io.micronaut.graphql.tools.gradle;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.gradle.workers.WorkQueue;
import org.gradle.workers.WorkerExecutor;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;

/**
 * Downloads the schema of a remote GraphQL server as SDL: it posts the standard introspection query to {@link #getEndpoint()} and
 * writes the result to {@link #getOutputFile()}, which the generation tasks read like any schema file. The plugin registers one
 * task, {@code downloadGraphQLSchema}, that no other task depends on, so a build reads the network only when it is asked to; register
 * more tasks of this type for more endpoints.
 *
 * <p>The task is untracked: its result is a function of a server, not of its inputs, so Gradle never considers it up to date or
 * restores it from the cache, and every run contacts the endpoint. It writes the file only when the content differs, and a failed
 * download leaves the previous file. It is compatible with the configuration cache: the headers are a {@link MapProperty} that is read
 * when the task runs, so a value that comes from {@code providers.environmentVariable} or {@code providers.gradleProperty} is not
 * stored in the cache entry.</p>
 */
@UntrackedTask(because = "The result is the schema of a remote server, which Gradle cannot model as an input, so every run asks the server")
public abstract class DownloadGraphQLSchemaTask extends DefaultTask {

    /** The default of {@link #getConnectTimeout()}. */
    static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);

    /** The default of {@link #getReadTimeout()}. */
    static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(30);

    /** The default of {@link #getMaxResponseBytes()}: 16 MiB. */
    static final long DEFAULT_MAX_RESPONSE_BYTES = 16L * 1024 * 1024;

    /**
     * Sets the defaults of the timeouts and of the limit of the response.
     */
    public DownloadGraphQLSchemaTask() {
        getConnectTimeout().convention(DEFAULT_CONNECT_TIMEOUT);
        getReadTimeout().convention(DEFAULT_READ_TIMEOUT);
        getMaxResponseBytes().convention(DEFAULT_MAX_RESPONSE_BYTES);
    }

    /**
     * The URL of the GraphQL endpoint, {@code http} or {@code https}, without user info; its path and query are sent, and neither is
     * ever shown: a message names the endpoint as its origin followed by {@code (path not shown)}. It has no default.
     *
     * @return the endpoint
     */
    @Input
    public abstract Property<String> getEndpoint();

    /**
     * The headers to send, by name, for example {@code Authorization}. The values are read when the task runs and are never logged. A
     * value taken from {@code providers.environmentVariable(...)} or {@code providers.gradleProperty(...)} stays out of the
     * configuration cache entry; a literal value is written into it, so keep a secret in a provider. The property is not an input of
     * the task: the task has no inputs that Gradle tracks.
     *
     * @return the headers
     */
    @Internal
    public abstract MapProperty<String, String> getHeaders();

    /**
     * The longest time to wait for the connection. The default is 10 seconds.
     *
     * @return the timeout
     */
    @Input
    public abstract Property<Duration> getConnectTimeout();

    /**
     * The longest time to wait for the answer of the server, from the request to the last byte of the response; the connection and
     * the answer together are cut off after the sum of the two timeouts. The default is 30 seconds.
     *
     * @return the timeout
     */
    @Input
    public abstract Property<Duration> getReadTimeout();

    /**
     * The most bytes of the response of the server that are read; a longer response fails the task before it is parsed. The default is
     * 16 MiB (16777216), which holds the introspection result of a schema of about 800 types of 25 fields each, with arguments and
     * descriptions; the largest value is 256 MiB (268435456). The response is parsed as JSON with a limit of
     * one value per 8 bytes of this setting as well.
     *
     * @return the limit in bytes
     */
    @Input
    public abstract Property<Long> getMaxResponseBytes();

    /**
     * The file that receives the SDL. The default is {@code remote-schema.graphqls} in the first schema directory of the spec
     * {@code main}, else of {@code graphqlTools.schemaDirs}, else {@code src/main/resources/graphql}, so the generation reads it without
     * more settings. Its directories are created.
     *
     * @return the file
     */
    @OutputFile
    public abstract RegularFileProperty getOutputFile();

    /**
     * The class path of the generator, which holds the download and graphql-java.
     *
     * @return the class path
     */
    @Classpath
    public abstract ConfigurableFileCollection getGeneratorClasspath();

    @Inject
    protected abstract WorkerExecutor getWorkerExecutor();

    /** Downloads the schema in an isolated worker, which holds the generator and graphql-java and nothing of the build. */
    @TaskAction
    public void download() {
        File output = getOutputFile().get().getAsFile();
        byte[] before = read(output.toPath());
        WorkQueue queue = getWorkerExecutor().classLoaderIsolation(spec -> spec.getClasspath().from(getGeneratorClasspath()));
        queue.submit(DownloadSchemaAction.class, parameters -> {
            parameters.getEndpoint().set(getEndpoint());
            parameters.getHeaders().set(getHeaders());
            parameters.getConnectTimeout().set(getConnectTimeout());
            parameters.getReadTimeout().set(getReadTimeout());
            parameters.getMaxResponseBytes().set(getMaxResponseBytes());
            parameters.getOutputFile().set(getOutputFile());
        });
        queue.await();
        if (Arrays.equals(before, read(output.toPath()))) {
            getLogger().lifecycle("The GraphQL schema in {} is unchanged.", output);
        } else {
            getLogger().lifecycle("Downloaded the GraphQL schema to {}.", output);
        }
    }

    private static byte[] read(Path file) {
        try {
            return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        } catch (IOException e) {
            throw new GradleException("Cannot read " + file, e);
        }
    }
}
