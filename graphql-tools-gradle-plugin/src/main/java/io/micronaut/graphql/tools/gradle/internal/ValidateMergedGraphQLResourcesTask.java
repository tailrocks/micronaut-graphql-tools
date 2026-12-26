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
import java.util.TreeMap;

/** Checks every configured spec against the merged resources output before Gradle handles that output. */
@DisableCachingByDefault(because = "Validates filesystem paths on every execution and has no outputs.")
public abstract class ValidateMergedGraphQLResourcesTask extends DefaultTask {

    private final InputRoots inputRoots = new InputRoots();

    /**
     * The project directory used to shorten paths in diagnostics.
     * @return the project directory path
     */
    @Input
    public abstract Property<String> getProjectDirectory();

    /**
     * The merged resource output directory.
     * @return the merged resources output path
     */
    @Input
    public abstract Property<String> getMergedResourcesDirectory();

    /**
     * Source and input roots that the merged output must not overwrite.
     * @return protected source and input directories keyed by description
     */
    @Input
    public abstract MapProperty<String, String> getProtectedDirectories();

    /**
     * Source output directories keyed by spec name, including disabled specs.
     * @return declared source output directories keyed by spec name
     */
    @Input
    public abstract MapProperty<String, String> getSpecOutputDirectories();

    /**
     * Resource output directories keyed by spec name, including disabled specs.
     * @return declared resource output directories keyed by spec name
     */
    @Input
    public abstract MapProperty<String, String> getSpecResourcesDirectories();

    /**
     * Source output directories of the generator tasks keyed by spec name, including disabled specs.
     * @return generator source output directories keyed by spec name
     */
    @Input
    public abstract MapProperty<String, String> getGeneratorOutputDirectories();

    /**
     * Resource output directories of the generator tasks keyed by spec name, including disabled specs.
     * @return generator resource output directories keyed by spec name
     */
    @Input
    public abstract MapProperty<String, String> getGeneratorResourcesDirectories();

    /**
     * The schema and operation directories of the specs, which neither output may overlap.
     *
     * @return the directories, which the action reads
     */
    @Internal
    public InputRoots getInputRoots() {
        return inputRoots;
    }

    /** Rejects any overlap before Gradle can clean or restore the merged output. */
    @TaskAction
    public void validate() {
        Map<String, String> mergedOutput = Map.of("the merged GraphQL resources directory", getMergedResourcesDirectory().get());
        new TreeMap<>(getSpecOutputDirectories().getOrElse(Map.of())).forEach((specName, path) ->
                PathValidation.verifyOutputDoesNotOverlap(specName, getProjectDirectory().get(), mergedOutput,
                        "output directory", "outputDirectory", new File(path)));
        new TreeMap<>(getSpecResourcesDirectories().getOrElse(Map.of())).forEach((specName, path) ->
                PathValidation.verifyOutputDoesNotOverlap(specName, getProjectDirectory().get(), mergedOutput,
                        "resources directory", "resourcesDirectory", new File(path)));
        new TreeMap<>(getGeneratorOutputDirectories().getOrElse(Map.of())).forEach((specName, path) ->
                PathValidation.verifyOutputDoesNotOverlap(specName, getProjectDirectory().get(), mergedOutput,
                        "generated source directory", "outputDirectory", new File(path)));
        new TreeMap<>(getGeneratorResourcesDirectories().getOrElse(Map.of())).forEach((specName, path) ->
                PathValidation.verifyOutputDoesNotOverlap(specName, getProjectDirectory().get(), mergedOutput,
                        "generated resources directory", "resourcesDirectory", new File(path)));
        Map<String, String> protectedDirectories = new LinkedHashMap<>(inputRoots.paths(getProjectDirectory().get()));
        protectedDirectories.putAll(getProtectedDirectories().getOrElse(Map.of()));
        PathValidation.verifyMergedResources(getProjectDirectory().get(), getMergedResourcesDirectory().get(), protectedDirectories);
    }
}
