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

import io.micronaut.graphql.tools.gradle.CodegenSpec;
import org.gradle.api.GradleException;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Pure path checks shared by the task boundary and the generation task's defensive check. */
public final class PathValidation {

    private static final int PHYSICAL_ATTEMPTS = 5;

    private PathValidation() {
    }

    public static String property(String specName, String property) {
        return "graphqlTools." + (CodegenSpec.MAIN.equals(specName) ? "codegen" : "codegen(\"" + specName + "\")") + "." + property;
    }

    public static void verifyDirectories(String specName, String projectDir, Map<String, String> protectedDirectories,
                                         String outputKind, String property, File directory) {
        Path dir = Path.of(path(directory));
        List<Map.Entry<String, String>> orderedDirectories = protectedDirectories.entrySet().stream()
                .sorted(Comparator.comparing(entry -> entry.getKey().startsWith("the source root ")))
                .toList();
        verifyDirectories(specName, projectDir, orderedDirectories, outputKind, property, dir, false);
        verifyDirectories(specName, projectDir, orderedDirectories, outputKind, property, dir, true);
    }

    private static void verifyDirectories(String specName, String projectDir, Iterable<Map.Entry<String, String>> protectedDirectories,
                                          String outputKind, String property, Path dir, boolean resolve) {
        Path comparisonDir = resolve ? physical(dir) : dir;
        for (Map.Entry<String, String> entry : protectedDirectories) {
            Path other = Path.of(entry.getValue());
            Path comparisonOther = resolve ? physical(other) : other;
            if (comparisonOther.startsWith(comparisonDir)) {
                String shown = shown(projectDir, dir);
                throw new GradleException("The " + outputKind + " of the spec '" + specName + "' (" + shown + ") "
                        + (comparisonOther.equals(comparisonDir) ? "is " : "holds ") + entry.getKey() + ". Set " + property(specName, property)
                        + " to a directory that only the task writes to, for example build/generated/"
                        + ("outputDirectory".equals(property) ? "sources" : "resources") + "/graphqlTools/" + specName + ".");
            }
            if (comparisonDir.startsWith(comparisonOther)) {
                throw new GradleException("The " + outputKind + " of the spec '" + specName + "' (" + shown(projectDir, dir) + ") overlaps "
                        + entry.getKey() + " (" + shown(projectDir, other) + "). Set " + property(specName, property)
                        + " to a directory that only the task writes to, for example build/generated/"
                        + ("outputDirectory".equals(property) ? "sources" : "resources") + "/graphqlTools/" + specName + ".");
            }
        }
    }

    public static void verifyProjectDirectory(String specName, String projectDir, String outputKind, String property, File directory) {
        Path dir = Path.of(path(directory));
        Path project = Path.of(projectDir).toAbsolutePath().normalize();
        boolean same = project.equals(dir);
        boolean holds = project.startsWith(dir);
        if (!holds) {
            Path physicalProject = physical(project);
            Path physicalDir = physical(dir);
            same = physicalProject.equals(physicalDir);
            holds = physicalProject.startsWith(physicalDir);
        }
        if (holds) {
            throw new GradleException("The " + outputKind + " of the spec '" + specName + "' (" + shown(projectDir, dir) + ") "
                    + (same ? "is the project directory" : "holds the project directory") + ". Set "
                    + property(specName, property) + " to a directory that only the task writes to, for example build/generated/"
                    + ("outputDirectory".equals(property) ? "sources" : "resources") + "/graphqlTools/" + specName + ".");
        }
    }

    public static void verifyOutputDoesNotOverlap(String specName, String projectDir, Map<String, String> otherOutputs,
                                                  String outputKind, String property, File directory) {
        Path output = Path.of(path(directory));
        verifyOutputDoesNotOverlap(specName, projectDir, otherOutputs, outputKind, property, output, false);
        verifyOutputDoesNotOverlap(specName, projectDir, otherOutputs, outputKind, property, output, true);
    }

    private static void verifyOutputDoesNotOverlap(String specName, String projectDir, Map<String, String> otherOutputs,
                                                    String outputKind, String property, Path output, boolean resolve) {
        Path comparisonOutput = resolve ? physical(output) : output;
        for (Map.Entry<String, String> entry : otherOutputs.entrySet()) {
            Path other = Path.of(entry.getValue());
            Path comparisonOther = resolve ? physical(other) : other;
            if (comparisonOther.startsWith(comparisonOutput) || comparisonOutput.startsWith(comparisonOther)) {
                throw new GradleException("The " + outputKind + " of the spec '" + specName + "' (" + shown(projectDir, output)
                        + ") overlaps " + entry.getKey() + " (" + shown(projectDir, other) + "). Set "
                        + property(specName, property) + " to a directory that only the task writes to, for example build/generated/"
                        + ("outputDirectory".equals(property) ? "sources" : "resources") + "/graphqlTools/" + specName + ".");
            }
        }
    }

    public static void verifyOwnDirectories(String specName, String projectDir, File output, File resources) {
        Path out = Path.of(path(output));
        Path res = Path.of(path(resources));
        if (overlaps(out, res)) {
            throw new GradleException("The output directory of the spec '" + specName + "' (" + shown(projectDir, out) + ") and its resources directory ("
                    + shown(projectDir, res) + ") overlap. Set " + property(specName, "resourcesDirectory") + " to a separate directory.");
        }
    }

    /**
     * Compares existing ancestors physically while retaining absent path components.
     * @param first the first path
     * @param second the second path
     * @return whether the paths overlap
     */
    public static boolean overlaps(Path first, Path second) {
        Path lexicalFirst = first.toAbsolutePath().normalize();
        Path lexicalSecond = second.toAbsolutePath().normalize();
        if (lexicalFirst.startsWith(lexicalSecond) || lexicalSecond.startsWith(lexicalFirst)) {
            return true;
        }
        Path a = physical(lexicalFirst);
        Path b = physical(lexicalSecond);
        return a.startsWith(b) || b.startsWith(a);
    }

    private static Path physical(Path path) {
        return physical(path, Path::toRealPath);
    }

    /**
     * Resolves symlinks of the deepest existing ancestor; an ancestor that a concurrent task removes meanwhile is looked up again.
     * @param path the path
     * @param realPath the resolver of an existing path
     * @return the physical path
     */
    static Path physical(Path path, RealPath realPath) {
        Path original = path.toAbsolutePath().normalize();
        try {
            for (int attempt = 1; ; attempt++) {
                Path ancestor = existingAncestor(original);
                try {
                    return realPath.resolve(ancestor).resolve(ancestor.relativize(original)).normalize();
                } catch (NoSuchFileException e) {
                    if (attempt == PHYSICAL_ATTEMPTS) {
                        throw e;
                    }
                }
            }
        } catch (IOException | SecurityException e) {
            throw new GradleException("Cannot resolve directory path '" + original + "' for GraphQL path validation.", e);
        }
    }

    private static Path existingAncestor(Path original) throws IOException {
        Path ancestor = original;
        while (true) {
            try {
                Files.readAttributes(ancestor, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                return ancestor;
            } catch (NoSuchFileException e) {
                ancestor = ancestor.getParent();
                if (ancestor == null) {
                    throw e;
                }
            }
        }
    }

    public static void verifyMergedResources(String projectDir, String directory, Map<String, String> protectedDirectories) {
        Path output = Path.of(directory);
        Path project = Path.of(projectDir).toAbsolutePath().normalize();
        if (project.startsWith(output) || physical(project).startsWith(physical(output))) {
            throw new GradleException("The merged GraphQL resources directory (" + shown(projectDir, output)
                    + ") overlaps the project directory. Set the build directory to a separate directory.");
        }
        for (Map.Entry<String, String> entry : protectedDirectories.entrySet()) {
            Path other = Path.of(entry.getValue());
            if (overlaps(output, other)) {
                throw new GradleException("The merged GraphQL resources directory (" + shown(projectDir, output)
                        + ") overlaps " + entry.getKey()
                        + ". Configure the build directory or input directory to avoid this overlap.");
            }
        }
    }

    public static String shown(String projectDir, Path dir) {
        Path base = Path.of(projectDir);
        return dir.startsWith(base) && !dir.equals(base) ? base.relativize(dir).toString().replace('\\', '/') : dir.toString();
    }

    public static String path(File file) {
        return file.toPath().toAbsolutePath().normalize().toString();
    }

    /** Resolves the real path of an existing path. */
    @FunctionalInterface
    interface RealPath {
        Path resolve(Path path) throws IOException;
    }
}
