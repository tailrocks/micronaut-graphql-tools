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
package io.micronaut.graphql.tools.codegen.golden;

import io.micronaut.graphql.tools.codegen.GeneratedFile;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The kotlinc of the build: all {@code .kt} files are compiled together, in a process of its own because the Kotlin compiler does not
 * share a class path with the tests, against the class path of the generated server sources (the system property
 * {@code codegen.server.classpath}). The sources and the classes go to a temporary directory that is deleted afterwards; nothing else
 * is written. A Java file in the files is passed to the compiler as a source to read, as {@code kotlinc} does with {@code .java} files.
 */
public final class KotlinInMemoryCompiler implements InMemoryCompiler {

    @Override
    public List<String> compile(List<GeneratedFile> files) {
        return compile(files, List.of());
    }

    /**
     * Compiles all files together with more entries on the class path, for example the classes of a hand-written Java type that the
     * generated code uses.
     *
     * @param files     the generated sources
     * @param classPath the extra class path entries
     * @return the compiler errors; empty when the sources compile
     */
    public List<String> compile(List<GeneratedFile> files, List<Path> classPath) {
        Path work = null;
        try {
            work = Files.createTempDirectory("kotlin-golden");
            Path sources = Files.createDirectories(work.resolve("src"));
            Path classes = Files.createDirectories(work.resolve("classes"));
            List<String> command = command(classes, classPath);
            for (GeneratedFile file : files) {
                if (file.path().endsWith(".kt")) {
                    Path target = sources.resolve(file.path());
                    Files.createDirectories(target.getParent());
                    Files.writeString(target, file.content(), StandardCharsets.UTF_8);
                    command.add(target.toString());
                }
            }
            KotlinCompilerProcess.Result run = KotlinCompilerProcess.run(command);
            return run.success() ? List.of() : run.output().lines().filter(line -> !line.isBlank()).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            delete(work);
        }
    }

    /**
     * Compiles several cases in one compiler process, which is what makes a spec with many variants cheap: the compiler JVM starts
     * once, not once per variant. Every case is written under a directory of its own, so the errors of the compiler are split back
     * by the file they name. The cases share one class path and one source tree, so each case needs a package of its own: two cases
     * that write the same file path are rejected.
     *
     * @param cases the generated sources by case name
     * @return the compiler errors by case name, with an empty list for a case that compiles
     */
    public Map<String, List<String>> compileAll(Map<String, List<GeneratedFile>> cases) {
        return compileAll(cases, Map.of());
    }

    /**
     * Like {@link #compileAll(Map)}, and a case that compiles also has its class loaded, which is how the JVM rejects a constructor
     * that is too wide: a failure to load is reported as an error of that case.
     *
     * @param cases the generated sources by case name
     * @param loads the fully qualified class to load by case name; a case that is not in the map is only compiled
     * @return the errors by case name, with an empty list for a case that compiles and loads
     */
    public Map<String, List<String>> compileAll(Map<String, List<GeneratedFile>> cases, Map<String, String> loads) {
        return compileAll(cases, loads, new LinkedHashMap<>());
    }

    /**
     * Like {@link #compileAll(Map, Map)}, and the classes that were loaded are kept for the caller. They stay usable after the call, as
     * the class that {@link #assertLoads} returns does: they are loaded and linked while the temporary output exists.
     *
     * @param cases  the generated sources by case name
     * @param loads  the fully qualified class to load by case name; a case that is not in the map is only compiled
     * @param loaded receives the loaded class by case name for every case that compiled and loaded
     * @return the errors by case name, with an empty list for a case that compiles and loads
     */
    public Map<String, List<String>> compileAll(Map<String, List<GeneratedFile>> cases, Map<String, String> loads,
                                                Map<String, Class<?>> loaded) {
        Path work = null;
        try {
            work = Files.createTempDirectory("kotlin-golden-batch");
            Path sources = Files.createDirectories(work.resolve("src"));
            Path classes = Files.createDirectories(work.resolve("classes"));
            List<String> command = command(classes, List.of());
            Set<String> seen = new HashSet<>();
            Map<String, String> prefixes = new LinkedHashMap<>();
            for (Map.Entry<String, List<GeneratedFile>> entry : cases.entrySet()) {
                Path caseDirectory = sources.resolve(entry.getKey());
                prefixes.put(entry.getKey(), caseDirectory + File.separator);
                for (GeneratedFile file : entry.getValue()) {
                    if (!file.path().endsWith(".kt")) {
                        continue;
                    }
                    if (!seen.add(file.path())) {
                        throw new IllegalArgumentException("Two cases of one batch write " + file.path() + "; give each case a package of its own");
                    }
                    Path target = caseDirectory.resolve(file.path());
                    Files.createDirectories(target.getParent());
                    Files.writeString(target, file.content(), StandardCharsets.UTF_8);
                    command.add(target.toString());
                }
            }
            KotlinCompilerProcess.Result run = KotlinCompilerProcess.run(command);
            Map<String, List<String>> errors = new LinkedHashMap<>();
            cases.keySet().forEach(name -> errors.put(name, new ArrayList<>()));
            if (!run.success()) {
                List<String> unattributed = new ArrayList<>();
                String current = null;
                for (String line : run.output().lines().filter(line -> !line.isBlank()).toList()) {
                    String owner = null;
                    for (Map.Entry<String, String> prefix : prefixes.entrySet()) {
                        if (line.contains(prefix.getValue())) {
                            owner = prefix.getKey();
                            break;
                        }
                    }
                    if (owner != null) {
                        current = owner;
                    }
                    // a continuation line (the source line, the caret) belongs to the case of the line before it
                    if (current != null) {
                        errors.get(current).add(line);
                    } else {
                        unattributed.add(line);
                    }
                }
                if (errors.values().stream().allMatch(List::isEmpty)) {
                    // a failure that names no file of a case, such as a missing class path entry, fails every case
                    cases.keySet().forEach(name -> errors.get(name).addAll(unattributed.isEmpty() ? List.of("kotlinc failed") : unattributed));
                }
            }
            if (!loads.isEmpty()) {
                try (URLClassLoader loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, getClass().getClassLoader())) {
                    loads.forEach((name, className) -> {
                        if (errors.containsKey(name) && errors.get(name).isEmpty()) {
                            try {
                                Class<?> type = loader.loadClass(className);
                                type.getDeclaredConstructors();
                                type.getDeclaredMethods();
                                loaded.put(name, type);
                            } catch (ClassNotFoundException e) {
                                errors.get(name).add("The Kotlin compiler did not produce " + className);
                            } catch (LinkageError e) {
                                errors.get(name).add(className + " does not load: " + e);
                            }
                        }
                    });
                }
            }
            return errors;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            delete(work);
        }
    }

    /**
     * Compiles and loads the generated Kotlin classes while their temporary output still exists.
     *
     * @param files the generated files to compile
     * @param className the name of the class to load
     * @return the loaded class
     */
    public Class<?> assertLoads(List<GeneratedFile> files, String className) {
        Path work = null;
        try {
            work = Files.createTempDirectory("kotlin-golden-load");
            Path sources = Files.createDirectories(work.resolve("src"));
            Path classes = Files.createDirectories(work.resolve("classes"));
            List<String> command = command(classes, List.of());
            for (GeneratedFile file : files) {
                if (file.path().endsWith(".kt")) {
                    Path target = sources.resolve(file.path());
                    Files.createDirectories(target.getParent());
                    Files.writeString(target, file.content(), StandardCharsets.UTF_8);
                    command.add(target.toString());
                }
            }
            KotlinCompilerProcess.Result run = KotlinCompilerProcess.run(command);
            if (!run.success()) {
                throw new AssertionError(run.output());
            }
            try (URLClassLoader loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, getClass().getClassLoader())) {
                Class<?> loaded = loader.loadClass(className);
                loaded.getDeclaredConstructors();
                loaded.getDeclaredMethods();
                return loaded;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (ClassNotFoundException e) {
            throw new AssertionError("The Kotlin compiler did not produce " + className, e);
        } finally {
            delete(work);
        }
    }

    private static List<String> command(Path classes, List<Path> extra) {
        List<String> classPath = new ArrayList<>(Arrays.asList(KotlinCompilerProcess.property("codegen.server.classpath").split(File.pathSeparator)));
        classPath.addAll(KotlinCompilerProcess.standardLibrary());
        extra.forEach(path -> classPath.add(path.toString()));
        return new ArrayList<>(List.of("-cp", String.join(File.pathSeparator, classPath), "-d", classes.toString()));
    }

    private static void delete(Path directory) {
        if (directory == null) {
            return;
        }
        try (Stream<Path> walk = Files.walk(directory)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException e) {
            // a temporary directory that stays behind is not a failure of the test
        }
    }
}
