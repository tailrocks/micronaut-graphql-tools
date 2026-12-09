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
import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.TreeSet;

/** Merges the generated resources of every enabled GraphQL codegen spec that publishes module type mappings or a binding index. */
@CacheableTask
public abstract class MergeTypeMappingsTask extends DefaultTask {

    private static final String MAPPINGS_PATH = "META-INF/micronaut-graphql-tools/type-mappings.properties";
    private static final String VERSION_PATH = "META-INF/micronaut-graphql-tools/codegen.properties";
    private static final String INDEX_PATH = "META-INF/micronaut-graphql-tools/binding-index";
    private static final String MAPPINGS_COMMENT = "# The GraphQL types of this module and the classes they map to.\n";

    /**
     * The spec resources, keyed by spec name. Only publishing specs contribute an input directory; all entries retain their
     * configured directory so the task can guard its output against overlap.
     *
     * @return the resources of the specs
     */
    @Nested
    public abstract MapProperty<String, SpecResources> getSpecs();

    /**
     * The directory that receives the merged module resources.
     *
     * @return the output directory
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /** Merges mappings in spec-name and SDL-name order and writes them without a time-dependent properties header. */
    @TaskAction
    public void merge() {
        Path output = getOutputDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        Map<String, SpecResources> specs = new TreeMap<>(getSpecs().getOrElse(Map.of()));
        for (SpecResources spec : specs.values()) {
            if (spec.getOutputDirectoryOverlaps().get()) {
                throw new GradleException("The merged GraphQL resources directory overlaps the generated sources directory of spec '"
                        + spec.getName().get() + "'. Set graphqlTools.codegen(\"" + spec.getName().get()
                        + "\").outputDirectory to a separate directory.");
            }
            if (spec.getResourcesDirectoryOverlaps().get()) {
                throw new GradleException("The merged GraphQL resources directory overlaps the resources directory of spec '"
                        + spec.getName().get() + "'. Set graphqlTools.codegen(\"" + spec.getName().get()
                        + "\").resourcesDirectory to a separate directory.");
            }
        }

        TreeMap<String, Mapping> mappings = new TreeMap<>();
        byte[] versionStamp = null;
        String versionSpec = null;
        try {
            Files.createDirectories(output);
            Path mappingsFile = output.resolve(MAPPINGS_PATH);
            Path versionFile = output.resolve(VERSION_PATH);
            Path metadata = mappingsFile.getParent();
            if (Files.exists(metadata)) {
                Files.deleteIfExists(mappingsFile);
                Files.deleteIfExists(versionFile);
            }
            deleteTree(output.resolve(INDEX_PATH));
            Map<String, String> indexOwners = new TreeMap<>();
            for (SpecResources spec : specs.values()) {
                if (spec.getGeneratesBindingIndex().get()) {
                    copyIndex(spec.getName().get(), spec.getGeneratedResourcesDirectory().get().getAsFile().toPath(), output, indexOwners);
                }
            }

            for (SpecResources spec : specs.values()) {
                if (!spec.getPublishes().get()) {
                    continue;
                }
                Path resources = spec.getGeneratedResourcesDirectory().get().getAsFile().toPath();
                Path sourceMappings = resources.resolve(MAPPINGS_PATH);
                if (Files.isRegularFile(sourceMappings)) {
                    readMappings(spec.getName().get(), sourceMappings, mappings);
                }
                Path sourceVersion = resources.resolve(VERSION_PATH);
                if (Files.isRegularFile(sourceVersion)) {
                    byte[] current = Files.readAllBytes(sourceVersion);
                    if (versionStamp == null) {
                        versionStamp = current;
                        versionSpec = spec.getName().get();
                    } else if (!Arrays.equals(versionStamp, current)) {
                        throw new GradleException("The specs '" + versionSpec + "' and '" + spec.getName().get()
                                + "' generated different codegen version stamps.");
                    }
                }
            }

            if (!mappings.isEmpty() || versionStamp != null) {
                Files.createDirectories(metadata);
            }
            if (!mappings.isEmpty()) {
                Files.writeString(mappingsFile, writeMappings(mappings), StandardCharsets.UTF_8);
            }
            if (versionStamp != null) {
                Files.write(versionFile, versionStamp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot merge the generated GraphQL resources into " + output, e);
        }
    }

    private static void copyIndex(String specName, Path resources, Path output, Map<String, String> owners) throws IOException {
        Path source = resources.resolve(INDEX_PATH);
        if (!Files.isDirectory(source)) {
            return;
        }
        try (var files = Files.walk(source)) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile).sorted()::iterator) {
                String relative = source.relativize(file).toString().replace('\\', '/');
                String previous = owners.putIfAbsent(relative, specName);
                if (previous != null) {
                    throw new GradleException("The specs '" + previous + "' and '" + specName
                            + "' both write the binding index resource '" + relative + "'. Give them different resolver packages.");
                }
                Path target = output.resolve(INDEX_PATH).resolve(relative);
                Files.createDirectories(target.getParent());
                Files.copy(file, target);
            }
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (var files = Files.walk(root)) {
            for (Path path : (Iterable<Path>) files.sorted(java.util.Comparator.reverseOrder())::iterator) {
                Files.delete(path);
            }
        }
    }

    private static void readMappings(String specName, Path file, Map<String, Mapping> mappings) {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(new InputStreamReader(input, StandardCharsets.ISO_8859_1));
        } catch (IOException | IllegalArgumentException e) {
            throw new GradleException("The type mappings file of spec '" + specName + "' cannot be read: " + file, e);
        }
        for (String type : new TreeSet<>(properties.stringPropertyNames())) {
            String className = properties.getProperty(type);
            Mapping previous = mappings.putIfAbsent(type, new Mapping(specName, className));
            if (previous != null && !previous.className().equals(className)) {
                throw new GradleException("The specs '" + previous.specName() + "' and '" + specName + "' map GraphQL type '"
                        + type + "' to '" + previous.className() + "' and '" + className + "'. A type can have only one mapping.");
            }
        }
    }

    private static String writeMappings(Map<String, Mapping> mappings) {
        StringBuilder result = new StringBuilder(MAPPINGS_COMMENT);
        mappings.forEach((type, mapping) -> result.append(escape(type, true)).append('=').append(escape(mapping.className(), false)).append('\n'));
        return result.toString();
    }

    private static String escape(String value, boolean key) {
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> result.append("\\\\");
                case '\t' -> result.append("\\t");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\f' -> result.append("\\f");
                case ' ' -> result.append(key || i == 0 ? "\\ " : " ");
                case '=', ':', '#', '!' -> result.append(key ? "\\" : "").append(c);
                default -> {
                    if (c < 0x20 || c > 0x7e) {
                        result.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        result.append(c);
                    }
                }
            }
        }
        return result.toString();
    }

    private record Mapping(String specName, String className) {
    }

    /** The name, publish flag and output directory of one spec, tracked as nested task inputs. */
    public abstract static class SpecResources {

        /** @return the spec name */
        @Input
        public abstract Property<String> getName();

        /** @return whether this spec contributes module resources */
        @Input
        public abstract Property<Boolean> getPublishes();

        /** @return whether this spec writes expected binding index manifests */
        @Input
        public abstract Property<Boolean> getGeneratesBindingIndex();

        /** @return whether this spec's sources directory overlaps the merged resource directory */
        @Input
        public abstract Property<Boolean> getOutputDirectoryOverlaps();

        /** @return whether this spec's resources directory overlaps the merged resource directory */
        @Input
        public abstract Property<Boolean> getResourcesDirectoryOverlaps();

        /** @return the generated sources directory */
        @Internal
        public abstract DirectoryProperty getOutputDirectory();

        /** @return the generated resources directory */
        @Internal
        public abstract DirectoryProperty getResourcesDirectory();

        /** @return the generator task's resources output directory */
        @Internal
        public abstract DirectoryProperty getGeneratedResourcesDirectory();

        /** @return the generator task's resources directory when this spec publishes */
        @InputDirectory
        @Optional
        @PathSensitive(PathSensitivity.RELATIVE)
        public Directory getInputDirectory() {
            return getPublishes().get() || getGeneratesBindingIndex().get() ? getGeneratedResourcesDirectory().get() : null;
        }
    }
}
