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

import org.gradle.api.InvalidUserCodeException;
import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.Provider;

import java.io.File;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The schema and operation directories that a path check protects. A directory can be the output of another task, which can be read
 * only after that task has run, so a check keeps the file collections and reads them in its action. A provider of their paths would be
 * read when the configuration cache stores the task, before any task has run. The entries of a directory property are kept each on
 * its own, so that an entry that cannot be read yet does not hide the others.
 */
public final class InputRoots {

    private final Map<String, Provider<List<FileCollection>>> roots = new LinkedHashMap<>();

    /**
     * Protects the directories of a collection.
     *
     * @param description what they are, the start of the description of each directory
     * @param directories the directories, one collection for each entry that can be read on its own
     */
    public void add(String description, Provider<List<FileCollection>> directories) {
        roots.put(description, directories);
    }

    /**
     * The directories that are known now, by description. An entry with an output of a task that has not run is left out: the check
     * of the spec that reads it runs after that task.
     *
     * @param projectDirectory the project directory, which shortens the paths of the descriptions
     * @return the paths by description
     */
    public Map<String, String> paths(String projectDirectory) {
        Map<String, String> result = new LinkedHashMap<>();
        roots.forEach((description, entries) -> {
            for (FileCollection directories : entries.get()) {
                Set<File> files;
                try {
                    files = directories.getFiles();
                } catch (InvalidUserCodeException notWrittenYet) {
                    continue;
                }
                for (File directory : files) {
                    String path = PathValidation.path(directory);
                    result.put(description + " " + PathValidation.shown(projectDirectory, Path.of(path)), path);
                }
            }
        });
        return result;
    }
}
