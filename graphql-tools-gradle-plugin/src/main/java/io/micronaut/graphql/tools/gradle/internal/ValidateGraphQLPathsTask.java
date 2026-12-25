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
package io.micronaut.graphql.tools.gradle.internal;

import org.gradle.api.DefaultTask;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/** Checks materialized paths before Gradle handles a generator task's outputs. */
@DisableCachingByDefault(because = "Validates filesystem paths on every execution and has no outputs.")
public abstract class ValidateGraphQLPathsTask extends DefaultTask {

    private final InputRoots inputRoots = new InputRoots();

    /**
     * Whether the corresponding generation spec is enabled.
     * @return whether generation is enabled
     */
    @Input
    public abstract Property<Boolean> getSpecEnabled();

    /**
     * The name of the spec, for diagnostics.
     * @return the spec name
     */
    @Input
    public abstract Property<String> getSpecName();

    /**
     * The project directory used to shorten paths in diagnostics.
     * @return the project directory path
     */
    @Input
    public abstract Property<String> getProjectDirectory();

    /**
     * The generator's source output directory.
     * @return the source output path
     */
    @Input
    public abstract Property<String> getOutputDirectory();

    /**
     * The generator's resource output directory.
     * @return the resource output path
     */
    @Input
    public abstract Property<String> getResourcesDirectory();

    /**
     * Directories that neither generator output may overlap.
     * @return protected directories keyed by description
     */
    @Input
    public abstract MapProperty<String, String> getProtectedDirectories();

    /**
     * Output directories of related plugin tasks that must not overlap either generator output.
     * @return related task output directories keyed by description
     */
    @Input
    public abstract MapProperty<String, String> getOtherOutputDirectories();

    /**
     * The schema and operation directories of the specs, which neither output may overlap.
     *
     * @return the directories, which the action reads
     */
    @Internal
    public InputRoots getInputRoots() {
        return inputRoots;
    }

    /** Validates before the output-producing task can inspect, clean, or restore its outputs. */
    @TaskAction
    public void validate() {
        String specName = getSpecName().get();
        String projectDirectory = getProjectDirectory().get();
        File output = new File(getOutputDirectory().get());
        File resources = new File(getResourcesDirectory().get());
        Map<String, String> protectedDirectories = new LinkedHashMap<>(inputRoots.paths(projectDirectory));
        protectedDirectories.putAll(getProtectedDirectories().get());
        PathValidation.verifyOwnDirectories(specName, projectDirectory, output, resources);
        PathValidation.verifyProjectDirectory(specName, projectDirectory, "output directory", "outputDirectory", output);
        PathValidation.verifyProjectDirectory(specName, projectDirectory, "resources directory", "resourcesDirectory", resources);
        PathValidation.verifyDirectories(specName, projectDirectory, protectedDirectories,
                "output directory", "outputDirectory", output);
        PathValidation.verifyDirectories(specName, projectDirectory, protectedDirectories,
                "resources directory", "resourcesDirectory", resources);
        PathValidation.verifyOutputDoesNotOverlap(specName, projectDirectory, getOtherOutputDirectories().get(),
                "output directory", "outputDirectory", output);
        PathValidation.verifyOutputDoesNotOverlap(specName, projectDirectory, getOtherOutputDirectories().get(),
                "resources directory", "resourcesDirectory", resources);
    }
}
