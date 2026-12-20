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

import io.micronaut.graphql.tools.codegen.GeneratedFile;
import io.micronaut.graphql.tools.codegen.schema.CodegenVersionFile;
import org.apache.maven.model.Resource;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.project.MavenProject;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

/**
 * The codegen stamps ({@value CodegenVersionFile#PATH}) of the executions of one project. When several executions publish, the stamp
 * of the last one is the stamp of the module. Each publishing execution therefore writes the union of its own packages and those of the
 * stamps that the executions before it left in the project, as the Gradle plugin merges the stamps of its specs, and an execution
 * that finds another version fails. Only the root of the last execution supplies the stamp to the resources goal: the resource roots of
 * the earlier ones exclude it. With the stamp in every root, a resources goal that compares timestamps (maven-resources-plugin before
 * 3.4.0, or {@code changeDetection} {@code timestamp}) would keep the stamp of the root it copied first, or of the root written last,
 * and not always the union.
 */
final class CodegenStamps {

    private static final String CONTEXT_KEY = CodegenStamps.class.getName() + ".stampRoots";

    private CodegenStamps() {
    }

    /**
     * Records that an execution published a resource root, when it holds a stamp, and takes the stamp from the resource roots of the
     * executions before it: this root, which holds the union, is the only one that supplies the stamp to the resources goal.
     *
     * @param project the project of the execution
     * @param root    the resource root of the execution
     */
    static void register(MavenProject project, Path root) {
        Path normalized = root.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized.resolve(CodegenVersionFile.PATH))) {
            return;
        }
        Set<Path> roots = new LinkedHashSet<>(roots(project));
        roots.remove(normalized);
        for (Resource resource : project.getResources()) {
            if (resource.getDirectory() != null && roots.contains(Path.of(resource.getDirectory()).toAbsolutePath().normalize())
                    && !resource.getExcludes().contains(CodegenVersionFile.PATH)) {
                resource.addExclude(CodegenVersionFile.PATH);
            }
        }
        roots.add(normalized);
        project.setContextValue(CONTEXT_KEY, roots.stream().map(Path::toString).toList());
    }

    /**
     * Reads the stamps of the executions that published before this one.
     *
     * @param project the project of the execution
     * @param own     the resource root of this execution, whose stamp is not an earlier one
     * @return what they stamped, or {@code null} when no other execution left a stamp
     * @throws MojoFailureException when two of the stamps are of different versions
     */
    static Earlier earlier(MavenProject project, Path own) throws MojoFailureException {
        Path self = own.toAbsolutePath().normalize();
        String version = null;
        Path versionRoot = null;
        TreeSet<String> packages = new TreeSet<>();
        boolean found = false;
        for (Path root : roots(project)) {
            Path file = root.resolve(CodegenVersionFile.PATH);
            if (root.equals(self) || !Files.isRegularFile(file)) {
                continue;
            }
            Properties stamp = parse(file);
            String stamped = stamp.getProperty(CodegenVersionFile.VERSION_KEY);
            if (found && !Objects.equals(version, stamped)) {
                throw different(versionRoot, version, root, stamped);
            }
            if (!found) {
                version = stamped;
                versionRoot = root;
                found = true;
            }
            packages.addAll(names(stamp));
        }
        return found ? new Earlier(version, packages) : null;
    }

    /**
     * The stamp of this execution with the packages of the earlier ones added.
     *
     * @param own     the stamp that the generator wrote
     * @param earlier what the earlier executions stamped
     * @return the stamp that lists the packages of both, of the version that all of them carry
     * @throws MojoFailureException when the earlier stamps are of another version than the one of the generator
     */
    static GeneratedFile union(GeneratedFile own, Earlier earlier) throws MojoFailureException {
        Properties stamp = new Properties();
        try {
            stamp.load(new StringReader(own.content()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String version = stamp.getProperty(CodegenVersionFile.VERSION_KEY);
        if (!Objects.equals(version, earlier.version())) {
            throw new MojoFailureException("The executions of this project wrote different codegen version stamps: this one " + version
                    + ", an earlier one " + earlier.version() + ". Build the module with one version of the plugin.");
        }
        List<String> packages = new ArrayList<>(names(stamp));
        packages.addAll(earlier.packages());
        return CodegenVersionFile.of(version, packages);
    }

    private static MojoFailureException different(Path first, String firstVersion, Path second, String secondVersion) {
        return new MojoFailureException("The executions of this project wrote different codegen version stamps: " + firstVersion + " in "
                + first + " and " + secondVersion + " in " + second + ". Build the module with one version of the plugin.");
    }

    private static Collection<String> names(Properties stamp) {
        List<String> names = new ArrayList<>();
        for (String name : stamp.getProperty(CodegenVersionFile.PACKAGES_KEY, "").split(",")) {
            if (!name.isBlank()) {
                names.add(name.trim());
            }
        }
        return names;
    }

    private static Properties parse(Path file) {
        Properties properties = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("The codegen stamp " + file + " cannot be read: " + e.getMessage(), e);
        }
        return properties;
    }

    private static List<Path> roots(MavenProject project) {
        Object value = project.getContextValue(CONTEXT_KEY);
        if (!(value instanceof Collection<?> roots)) {
            return List.of();
        }
        List<Path> paths = new ArrayList<>();
        for (Object root : roots) {
            paths.add(Path.of(root.toString()));
        }
        return List.copyOf(paths);
    }

    /**
     * What the earlier executions stamped.
     *
     * @param version  the version that they all stamped
     * @param packages the union of their packages
     */
    record Earlier(String version, Set<String> packages) {

        /** @return a text that changes when the version or a package of the earlier stamps changes */
        String fingerprint() {
            return version + ":" + String.join(",", packages);
        }
    }
}
