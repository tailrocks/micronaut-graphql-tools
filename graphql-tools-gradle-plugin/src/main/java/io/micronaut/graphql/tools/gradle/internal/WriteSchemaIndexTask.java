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
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Writes the schema index of an application, {@code META-INF/micronaut-graphql-tools/schema-index.txt}: the classpath paths of its
 * schema files, one per line. A native image cannot list a classpath directory, so the runtime reads the index instead. The format is
 * the one of the runtime reader: a line that starts with {@code #} is a comment.
 */
@CacheableTask
public abstract class WriteSchemaIndexTask extends DefaultTask {

    /** The classpath path of the index. */
    public static final String INDEX_PATH = "META-INF/micronaut-graphql-tools/schema-index.txt";

    private static final String SCHEMA_SUFFIX = ".graphqls";

    /**
     * The schema directories that are resources, keyed by the path of the directory relative to the project directory, with the
     * classpath prefix of the directory (its path relative to its resource root, empty for the root itself) as the value. Both are
     * relative, so that the input does not depend on where the project is.
     *
     * @return the schema directories
     */
    @Input
    public abstract MapProperty<String, String> getDirectories();

    /**
     * The classpath paths that the index lists, sorted. They are the only input that is derived from the schema files: the index holds
     * their names, so a change of the content of a schema file does not run the task, and a new, removed or renamed file does. The
     * directories are walked when Gradle checks the task, not when it is configured, so that a stored configuration cache entry does
     * not hold a stale list.
     *
     * @return the paths that the index lists
     */
    @Input
    public List<String> getIndexedPaths() {
        return List.copyOf(indexedPaths());
    }

    /**
     * The directory that {@link #getDirectories()} is relative to.
     *
     * @return the project directory
     */
    @Internal
    public abstract DirectoryProperty getProjectDirectory();

    /**
     * The resource directory that receives the index. It holds the index only.
     *
     * @return the output directory
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /** Writes the index, or no file when the directories hold no schema file. */
    @TaskAction
    public void write() {
        Path output = getOutputDirectory().get().getAsFile().toPath();
        TreeSet<String> paths = indexedPaths();
        Path index = output.resolve(INDEX_PATH);
        try {
            if (Files.exists(output)) {
                try (Stream<Path> existing = Files.walk(output)) {
                    for (Path path : (Iterable<Path>) existing.sorted(Comparator.reverseOrder())::iterator) {
                        if (!path.equals(output)) {
                            Files.delete(path);
                        }
                    }
                }
            }
            if (paths.isEmpty()) {
                return;
            }
            Files.createDirectories(index.getParent());
            StringBuilder text = new StringBuilder("# GraphQL schema files, one classpath path per line\n");
            paths.forEach(path -> text.append(path).append('\n'));
            Files.writeString(index, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write the schema index " + index, e);
        }
    }

    private TreeSet<String> indexedPaths() {
        Path project = getProjectDirectory().get().getAsFile().toPath();
        TreeSet<String> paths = new TreeSet<>();
        for (Map.Entry<String, String> directory : getDirectories().get().entrySet()) {
            collect(project.resolve(directory.getKey()).normalize(), directory.getValue(), paths);
        }
        return paths;
    }

    private static void collect(Path directory, String prefix, TreeSet<String> paths) {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (Stream<Path> files = Files.walk(directory)) {
            files.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(SCHEMA_SUFFIX))
                    .forEach(file -> {
                        String relative = invariant(directory.relativize(file));
                        paths.add(prefix.isEmpty() ? relative : prefix + "/" + relative);
                    });
        } catch (IOException e) {
            throw new GradleException("Cannot read the schema directory " + directory, e);
        }
    }

    private static String invariant(Path path) {
        StringBuilder text = new StringBuilder();
        for (Path part : path) {
            if (text.length() > 0) {
                text.append('/');
            }
            text.append(part);
        }
        return text.toString();
    }
}
