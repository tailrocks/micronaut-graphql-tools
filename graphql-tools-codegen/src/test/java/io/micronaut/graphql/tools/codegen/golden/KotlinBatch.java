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

import io.micronaut.graphql.tools.codegen.Diagnostic;
import io.micronaut.graphql.tools.codegen.GeneratedFile;
import io.micronaut.graphql.tools.codegen.GenerationResult;
import io.micronaut.graphql.tools.codegen.GraphQLCodeGenerator;
import io.micronaut.graphql.tools.codegen.Options;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The Kotlin cases of one spec, compiled by one {@link KotlinInMemoryCompiler#compileAll} call the first time a case asks for its
 * result, so a spec with many Kotlin rows starts the compiler JVM once. A case that does not compile fails its own assertion with its
 * own compiler errors; a case that names a class to load also has that class loaded, and {@link #assertLoads} returns it. Every case
 * needs a package of its own, which {@link #generate} takes from the options.
 */
public final class KotlinBatch {

    private final Map<String, Supplier<List<GeneratedFile>>> cases = new LinkedHashMap<>();
    private final Map<String, String> loads = new LinkedHashMap<>();
    private final Map<String, Class<?>> classes = new LinkedHashMap<>();
    private Map<String, List<String>> errors;

    /**
     * Adds a case that has to compile.
     *
     * @param name  the name of the case, used for its directory and in the failure message
     * @param files the generated sources of the case, called once when the batch is compiled
     * @return this batch
     */
    public KotlinBatch add(String name, Supplier<List<GeneratedFile>> files) {
        return add(name, files, null);
    }

    /**
     * Adds a case that has to compile and whose class has to load.
     *
     * @param name      the name of the case
     * @param files     the generated sources of the case
     * @param className the class to load after the compile, or null for none
     * @return this batch
     */
    public synchronized KotlinBatch add(String name, Supplier<List<GeneratedFile>> files, String className) {
        if (errors != null) {
            throw new IllegalStateException("The batch is compiled already");
        }
        if (cases.put(name, files) != null) {
            throw new IllegalArgumentException("The case " + name + " is added twice");
        }
        if (className != null) {
            loads.put(name, className);
        }
        return this;
    }

    /**
     * Fails with the compiler errors of the case when its sources do not compile or its class does not load.
     *
     * @param name the name of a case of the batch
     */
    public void assertCompiles(String name) {
        List<String> found = errors(name);
        if (!found.isEmpty()) {
            throw new AssertionError("The generated sources of case " + name + " do not compile:\n" + String.join("\n", found));
        }
    }

    /**
     * Fails like {@link #assertCompiles} and returns the class that the case named to load. The class is loaded and linked, so its
     * constructors and methods can be used by reflection.
     *
     * @param name the name of a case of the batch that was added with a class name
     * @return the loaded class
     */
    public Class<?> assertLoads(String name) {
        assertCompiles(name);
        Class<?> loaded;
        synchronized (this) {
            loaded = classes.get(name);
        }
        if (loaded == null) {
            throw new IllegalArgumentException("The case " + name + " was added without a class to load");
        }
        return loaded;
    }

    private synchronized List<String> errors(String name) {
        if (errors == null) {
            Map<String, List<GeneratedFile>> sources = new LinkedHashMap<>();
            cases.forEach((key, files) -> {
                try {
                    sources.put(key, files.get());
                } catch (RuntimeException | AssertionError e) {
                    throw new AssertionError("The sources of the case " + key + " could not be generated: " + e.getMessage(), e);
                }
            });
            errors = new KotlinInMemoryCompiler().compileAll(sources, loads, classes);
        }
        List<String> found = errors.get(name);
        if (found == null) {
            throw new IllegalArgumentException("The case " + name + " is not in the batch");
        }
        return found;
    }

    /**
     * Generates the files of a schema in a temporary directory and fails when the generator reports an error.
     *
     * @param schema  the schema text
     * @param options the options, with the package of the case
     * @return the generated files
     */
    public static List<GeneratedFile> generate(String schema, Options options) {
        Path directory = null;
        try {
            directory = Files.createTempDirectory("kotlin-batch");
            Path file = Files.writeString(directory.resolve("schema.graphqls"), schema);
            GenerationResult result = GraphQLCodeGenerator.builder().withSchemaFiles(file).withOutputDirectory(directory.resolve("out"))
                    .withOptions(options).build().generate();
            if (result.diagnostics().stream().anyMatch(d -> d.severity() == Diagnostic.Severity.ERROR)) {
                throw new AssertionError(result.diagnostics().toString());
            }
            return result.files();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            if (directory != null) {
                try (Stream<Path> walk = Files.walk(directory)) {
                    walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
                } catch (IOException e) {
                    // a temporary directory that stays behind is not a failure of the test
                }
            }
        }
    }
}
