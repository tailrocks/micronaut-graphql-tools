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

import io.micronaut.graphql.tools.codegen.download.SchemaDownload;
import io.micronaut.graphql.tools.codegen.download.SchemaDownloadException;
import io.micronaut.graphql.tools.codegen.download.SchemaDownloadRequest;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.workers.WorkAction;
import org.gradle.workers.WorkParameters;

import java.time.Duration;

/**
 * The work that {@link DownloadGraphQLSchemaTask} submits. It runs in a class loader that holds the generator, so that graphql-java
 * stays off the class path of the build, and reports a failed download with its message alone, which holds no header value.
 */
public abstract class DownloadSchemaAction implements WorkAction<DownloadSchemaAction.Parameters> {

    @Override
    public void execute() {
        Parameters parameters = getParameters();
        try {
            SchemaDownloadRequest request = SchemaDownloadRequest.of(parameters.getEndpoint().getOrNull(), parameters.getHeaders().get(),
                    parameters.getConnectTimeout().get(), parameters.getReadTimeout().get(),
                    parameters.getMaxResponseBytes().get());
            SchemaDownload.download(request, parameters.getOutputFile().get().getAsFile().toPath());
        } catch (SchemaDownloadException e) {
            throw new GradleException(e.getMessage());
        }
    }

    /** The parameters: strings, durations, a number and a file, which cross the class loader of the worker. */
    public interface Parameters extends WorkParameters {

        /**
         * The URL of the endpoint.
         *
         * @return the endpoint
         */
        Property<String> getEndpoint();

        /**
         * The headers by name.
         *
         * @return the headers
         */
        MapProperty<String, String> getHeaders();

        /**
         * The connect timeout.
         *
         * @return the timeout
         */
        Property<Duration> getConnectTimeout();

        /**
         * The read timeout.
         *
         * @return the timeout
         */
        Property<Duration> getReadTimeout();

        /**
         * The most bytes of the response to read.
         *
         * @return the limit
         */
        Property<Long> getMaxResponseBytes();

        /**
         * The file that receives the SDL.
         *
         * @return the file
         */
        RegularFileProperty getOutputFile();
    }
}
