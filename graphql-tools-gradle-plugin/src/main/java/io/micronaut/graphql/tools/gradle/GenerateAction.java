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

import graphql.language.Definition;
import graphql.language.Document;
import graphql.language.ScalarTypeDefinition;
import graphql.parser.InvalidSyntaxException;
import graphql.parser.Parser;
import io.micronaut.graphql.tools.codegen.Diagnostic;
import io.micronaut.graphql.tools.codegen.GeneratedFile;
import io.micronaut.graphql.tools.codegen.GeneratedReference;
import io.micronaut.graphql.tools.codegen.GenerationResult;
import io.micronaut.graphql.tools.codegen.GraphQLCodeGenerator;
import io.micronaut.graphql.tools.codegen.Mode;
import io.micronaut.graphql.tools.codegen.Options;
import io.micronaut.graphql.tools.codegen.OptionsResult;
import io.micronaut.graphql.tools.codegen.schema.SchemaFileSelector;
import org.gradle.api.GradleException;
import org.gradle.workers.WorkAction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.File;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The work that {@link GenerateGraphQLTask} submits. It runs in a class loader that holds the generator, reads the options from
 * their string form, runs the generator and writes each generated file whose content differs from what the file holds: the type mappings and codegen version files into the resources directory, every other file into the sources directory.
 * An error diagnostic fails the build with every message.
 */
public abstract class GenerateAction implements WorkAction<GenerateParameters> {

    private static final Logger LOGGER = LoggerFactory.getLogger(GenerateAction.class);

    @Override
    public void execute() {
        GenerateParameters parameters = getParameters();
        OptionsResult parsed = Options.fromMap(parameters.getOptions().get());
        report(parsed.diagnostics());
        fail(parsed.diagnostics());
        List<Diagnostic> validation = parsed.options().validate();
        report(validation);
        fail(validation);
        List<Path> schemaFiles = selectSchemaFiles(parameters, parsed.options());
        if (schemaFiles.isEmpty()) {
            throw new GradleException("No GraphQL schema file found in " + parameters.getSchemaDirectories().getFiles()
                    + " for the includes " + parsed.options().includes() + " and the excludes " + parsed.options().excludes() + ".");
        }
        rejectScalarTypeMappings(parameters.getTypeMappingKeys().getOrElse(Set.of()), schemaFiles);
        GraphQLCodeGenerator.Builder builder = GraphQLCodeGenerator.builder()
                .withSchemaFiles(schemaFiles)
                .withOutputDirectory(parameters.getOutputDirectory().get().getAsFile().toPath())
                .withDependencies(parameters.getDependencies().getFiles().stream().map(File::toPath).toList())
                .withOptions(parsed.options());
        if (parsed.options().mode() == Mode.CLIENT) {
            builder.withOperationDirectories(operationRoots(parameters));
        }
        GenerationResult result;
        try (URLClassLoader classes = modelInterfaceClasses(parameters)) {
            result = builder.withModelInterfaceClasses(classes).build().generate();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        report(result.diagnostics().stream().filter(diagnostic -> !validation.contains(diagnostic)).toList());
        fail(result.diagnostics());
        referenceCheck(parsed.options(), parameters, result);
        Path sources = parameters.getOutputDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path resources = parameters.getResourcesDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        for (GeneratedFile file : result.files()) {
            write(file.isResource() ? resources : sources, file);
        }
    }

    /**
     * Checks the generated files against the reference directory of the options, or rewrites it when {@code refresh} is set. The
     * check fails the task with the missing and extra files and the unified diff of the first differing file.
     */
    private static void referenceCheck(Options options, GenerateParameters parameters, GenerationResult result) {
        if (options.referenceDirectory() == null) {
            return;
        }
        Path project = parameters.getProjectDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path reference = project.resolve(options.referenceDirectory()).normalize();
        try {
            if (options.refresh()) {
                GeneratedReference.refresh(project, reference, result.files());
                return;
            }
            GeneratedReference.Check check = GeneratedReference.check(project, reference, result.files());
            if (!check.passed()) {
                StringBuilder message = new StringBuilder("The generated sources differ from the reference directory " + reference + ".");
                check.missing().forEach(path -> message.append("\nMissing generated file ").append(path).append(" (the reference has it)"));
                check.extra().forEach(path -> message.append("\nExtra generated file ").append(path).append(" (no reference file)"));
                if (check.unifiedDiff() != null) {
                    message.append('\n').append(check.unifiedDiff());
                }
                message.append("\nReview the differences, then set refresh = true once to rewrite the reference directory.");
                throw new GradleException(message.toString());
            }
        } catch (IllegalArgumentException e) {
            throw new GradleException(e.getMessage(), e);
        }
    }

    /** A loader of the compile class path whose parent is the platform loader, so only the JDK and that class path resolve. */
    private static URLClassLoader modelInterfaceClasses(GenerateParameters parameters) {
        URL[] urls = parameters.getModelInterfaceClasspath().getFiles().stream().map(file -> {
            try {
                return file.toURI().toURL();
            } catch (MalformedURLException e) {
                throw new UncheckedIOException(e);
            }
        }).toArray(URL[]::new);
        return new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
    }

    private static void rejectScalarTypeMappings(Set<String> keys, List<Path> schemaFiles) {
        if (keys.stream().noneMatch(key -> !key.contains("."))) {
            return;
        }
        Set<String> scalars = new TreeSet<>();
        for (Path file : schemaFiles) {
            try {
                Document document = Parser.parse(Files.readString(file, StandardCharsets.UTF_8));
                for (Definition<?> definition : document.getDefinitions()) {
                    if (definition instanceof ScalarTypeDefinition scalar) {
                        scalars.add(scalar.getName());
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (InvalidSyntaxException e) {
                continue;
            }
        }
        for (String key : new TreeSet<>(keys)) {
            if (scalars.contains(key)) {
                throw new GradleException("typeMappings has the key '" + key + "', which is a custom scalar of the schema. Set its class in "
                        + "scalars { register(\"" + key + "\") { type = \"...\" } }; typeMappings is for field coordinates (Type.field) "
                        + "and the classes of object, enum and input types.");
            }
        }
    }

    /**
     * The operation directories by label. The label is the path of the directory relative to the project directory, so a diagnostic
     * that names two documents of one operation names two paths that the build file also shows. Without an operation directory the
     * schema directories are read, as the generator does.
     */
    private static Map<String, Path> operationRoots(GenerateParameters parameters) {
        Path project = parameters.getProjectDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        Map<String, Path> roots = new LinkedHashMap<>();
        Collection<File> directories = parameters.getOperationDirectories().getFiles();
        for (File directory : new TreeSet<>(directories.isEmpty() ? parameters.getSchemaDirectories().getFiles() : directories)) {
            Path root = directory.toPath().toAbsolutePath().normalize();
            roots.put(label(project, root), root);
        }
        return roots;
    }

    private static String label(Path project, Path root) {
        try {
            return project.relativize(root).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            return root.toString().replace('\\', '/');
        }
    }

    private static List<Path> selectSchemaFiles(GenerateParameters parameters, Options options) {
        List<Path> files = new ArrayList<>();
        for (File directory : new TreeSet<>(parameters.getSchemaDirectories().getFiles())) {
            try {
                files.addAll(SchemaFileSelector.select(directory.toPath(), options.includes(), options.excludes()));
            } catch (UncheckedIOException e) {
                throw new GradleException("[" + Diagnostic.SCHEMA_FILE_UNREADABLE + "] The schema directory " + directory
                        + " cannot be listed: " + e.getCause().getMessage(), e);
            }
        }
        return files;
    }

    private static void report(List<Diagnostic> diagnostics) {
        for (Diagnostic diagnostic : diagnostics) {
            String text = "[" + diagnostic.code() + "] " + diagnostic.message();
            if (diagnostic.isError()) {
                LOGGER.error(text);
            } else {
                LOGGER.warn(text);
            }
        }
    }

    private static void fail(List<Diagnostic> diagnostics) {
        List<Diagnostic> errors = diagnostics.stream().filter(Diagnostic::isError).toList();
        if (!errors.isEmpty()) {
            throw new GradleException("The GraphQL code generator reported " + errors.size() + " error(s):\n"
                    + errors.stream().map(d -> "  [" + d.code() + "] " + d.message()).collect(Collectors.joining("\n")));
        }
    }

    private static void write(Path root, GeneratedFile file) {
        Path target = root.resolve(file.path()).normalize();
        if (!target.startsWith(root)) {
            throw new GradleException("The generator produced a file outside the output directory: " + file.path());
        }
        try {
            Files.createDirectories(target.getParent());
            byte[] content = file.content().getBytes(StandardCharsets.UTF_8);
            if (!Files.exists(target) || !java.util.Arrays.equals(Files.readAllBytes(target), content)) {
                Files.write(target, content);
            }
        } catch (IOException e) {
            throw new GradleException("Cannot write " + target, e);
        }
    }
}
