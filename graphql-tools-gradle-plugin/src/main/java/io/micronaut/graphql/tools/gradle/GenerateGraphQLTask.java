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

import io.micronaut.graphql.tools.gradle.internal.InputRoots;
import io.micronaut.graphql.tools.gradle.internal.PathValidation;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.workers.WorkQueue;
import org.gradle.workers.WorkerExecutor;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Generates sources from the schema files of one {@link CodegenSpec}, and in client mode from its operation documents. The task is
 * cacheable: its inputs are the schema directories, the operation directories, the
 * options in their string form, the generator's class path and the dependency class path. It recreates its output directory before every run, so a type that
 * the schema no longer has leaves no stale source, and it runs the generator in a worker with its own class loader, so that the
 * generator and its dependencies stay off the build's class path.
 */
@CacheableTask
public abstract class GenerateGraphQLTask extends DefaultTask {

    /** Separates the components of an entry of the dependency labels; a component name has no such character. */
    static final String LABEL_SEPARATOR = "\n";

    private static final String MAPPINGS_PATH = "META-INF/micronaut-graphql-tools/type-mappings.properties";

    /** How many of the files that stay a warning names. */
    private static final int NAMED_FILES = 20;

    /** The schema and operation directories of the specs, which the action reads; see {@link InputRoots}. */
    final InputRoots inputRoots = new InputRoots();

    /**
     * A refresh writes the reference directory, which is an input of the task and not an output. A cached result would skip that
     * write, and an up-to-date result would too: a reference directory that was deleted after a refresh ran, with the outputs still in
     * place, would stay missing. So a refresh is never restored from the cache and never up to date. The reference directory is not
     * made an output instead, because a check only reads it, and an input that is also an output of the same task breaks its
     * fingerprint.
     */
    public GenerateGraphQLTask() {
        getOutputs().doNotCacheIf("the refresh writes the reference directory, which is not an output of the task",
                task -> refreshes((GenerateGraphQLTask) task));
        getOutputs().upToDateWhen(task -> !refreshes((GenerateGraphQLTask) task));
    }

    private static boolean refreshes(GenerateGraphQLTask task) {
        return Boolean.parseBoolean(task.getOptions().get().get("refresh"));
    }

    /**
     * The schema directories. The worker selects the schema files in them with the options {@code includes} and {@code excludes},
     * which are part of {@link #getOptions()}, so the selection uses the generator's own globs.
     *
     * @return the schema directories
     */
    @InputFiles
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getSchemaDirectories();

    /**
     * The operation directories of client mode, empty for server mode. Like the schema directories they are inputs by the relative
     * path and the content of their files, not by their location, so a directory that moves keeps the cache key. The worker selects
     * the files in them with the options {@code client.operations.includes} and {@code client.operations.excludes}.
     *
     * @return the operation directories
     */
    @InputFiles
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getOperationDirectories();

    /**
     * Whether operation directories are configured. Without any the worker reads the operation documents from the schema directories,
     * so a configured directory that is empty must not fingerprint like none.
     *
     * @return whether the spec sets operation directories
     */
    @Input
    public abstract Property<Boolean> getOperationDirectoriesConfigured();

    /**
     * The configured operation directories that do not exist. Gradle ignores a missing root when it fingerprints the directories, but
     * the generator reports it as an error, so it must change the inputs and never pass as up to date.
     *
     * @return the paths of the missing directories, in a stable order
     */
    @Input
    public List<String> getMissingOperationDirectories() {
        return new TreeSet<>(getOperationDirectories().getFiles()).stream().filter(directory -> !directory.isDirectory())
                .map(File::getAbsolutePath).toList();
    }

    /**
     * The options in their string form, the input of {@code Options.fromMap}.
     *
     * @return the options
     */
    @Input
    public abstract MapProperty<String, String> getOptions();

    /**
     * The paths of the client options that the spec sets while its mode is not {@code CLIENT}, for example {@code client.style}. The
     * task fails the build with them before it runs the generator, whose own diagnostic names the generator's option keys.
     *
     * @return the paths, empty for a valid spec
     */
    @Input
    public abstract ListProperty<String> getClientOptionsSetInServerMode();

    /**
     * The keys of the {@code typeMappings} property of the spec. They are in {@link #getOptions()} too, but the options do not tell a
     * key of {@code typeMappings} from one that {@code scalars} sets, so the keys are an input of their own: the worker fails the build
     * when a key is a custom scalar of the schema, and an up-to-date or cached result must not skip that check.
     *
     * @return the keys
     */
    @Input
    public abstract SetProperty<String> getTypeMappingKeys();

    /**
     * The class path of the generator.
     *
     * @return the class path
     */
    @Classpath
    public abstract ConfigurableFileCollection getGeneratorClasspath();

    /**
     * The jars and class directories of the project's dependencies, whose type mappings file the generator reads. It is empty when the
     * option {@code typeMappingsFromDependencies} is off. Gradle resolves it when the task runs, not when the build is configured.
     *
     * @return the class path
     */
    @Classpath
    public abstract ConfigurableFileCollection getDependencyClasspath();

    /**
     * The compile class path that the generator checks the names of the option {@code modelInterfaces} against. It is empty unless the
     * option is set, and its values are then the same as without the option. The property itself is new, so an upgrade that adds it
     * re-runs the task once, even without the option. Gradle resolves it when the task runs, not when the build is configured.
     *
     * @return the class path
     */
    @Classpath
    @Optional
    public abstract ConfigurableFileCollection getModelInterfaceClasspath();

    /**
     * The components of each directory of {@link #getDependencyClasspath()}, in the same order, as their display names, separated by a
     * newline: Gradle reuses one transform output for components whose mappings file is the same, and the class path then has that
     * directory once. They name the directories that
     * the generator reads, so a warning about two dependencies names them and not a path of the Gradle transform cache. They are no
     * input of their own: {@link #getMappingDependencyLabels()} is the input, and it keeps only the dependencies that have a mappings
     * file.
     *
     * @return the artifacts
     */
    @Internal
    public abstract ListProperty<String> getDependencyLabels();

    /**
     * The labels of the dependencies that carry a type mappings file, in the order of {@link #getDependencyClasspath()}. The generator
     * reads the files in the order of these labels and the first mapping wins, while the fingerprint of the class path ignores the name
     * of a directory, so the labels are an input: replacing a dependency by another one with the same mappings file changes the winner
     * of a duplicate mapping and so must change the cache key. A dependency without a mappings file is left out, so an unrelated
     * dependency does not invalidate the task. The value is computed when Gradle fingerprints the inputs, after the transforms ran.
     *
     * @return the labels
     */
    @Input
    public List<String> getMappingDependencyLabels() {
        List<String> labels = new ArrayList<>();
        for (Dependency dependency : dependencies()) {
            if (Files.isRegularFile(dependency.directory().toPath().resolve(MAPPINGS_PATH))) {
                labels.addAll(dependency.labels());
            }
        }
        return labels;
    }

    /**
     * The version of the plugin, which every GraphQL tools artifact of the build must resolve to.
     *
     * @return the version
     */
    @Input
    public abstract Property<String> getPluginVersion();

    /**
     * The GraphQL tools artifacts that the generator class path, the compile class path and the annotation processor path of the project
     * resolve to, as {@code configuration:name:version} in a stable order.
     *
     * @return the resolved artifacts
     */
    @Input
    public abstract ListProperty<String> getResolvedToolsArtifacts();

    /**
     * The directory that receives the generated sources.
     *
     * @return the directory
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * The reviewed directory of the spec, when it has one. As an input, a changed reference file runs the task again. A refresh writes
     * the directory, so the next build runs the task once more and writes the same files; then it is up to date.
     *
     * @return the directory, unset when the spec has no reference directory
     */
    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    @Optional
    public abstract DirectoryProperty getReferenceInput();

    /**
     * The directory that receives the resources generated for this spec, including its type mappings file and codegen version stamp.
     *
     * @return the directory
     */
    @OutputDirectory
    public abstract DirectoryProperty getResourcesDirectory();

    /**
     * The name of the spec, for the messages of the checks that run before the task deletes anything.
     *
     * @return the name
     */
    @Internal
    public abstract Property<String> getSpecName();

    /**
     * The directories that the output and resources directories must not equal or contain, by description.
     *
     * @return the directories
     */
    @Internal
    public abstract MapProperty<String, String> getProtectedDirectories();

    /**
     * The id of the plugin that compiles the language of the spec when it is not applied, empty otherwise.
     *
     * @return the plugin id or an empty string
     */
    @Internal
    public abstract Property<String> getMissingLanguagePlugin();

    @Inject
    protected abstract WorkerExecutor getWorkerExecutor();

    @Inject
    protected abstract FileSystemOperations getFileSystemOperations();

    @Inject
    protected abstract ProjectLayout getProjectLayout();

    private void verifyDirectories(File output, File resources) {
        String spec = getSpecName().get();
        String projectDirectory = getProjectLayout().getProjectDirectory().getAsFile().getAbsolutePath();
        String plugin = getMissingLanguagePlugin().getOrElse("");
        if (!plugin.isEmpty()) {
            throw new GradleException("The spec '" + spec + "' has language " + getOptions().get().getOrDefault("language", "") + ", but the plugin "
                    + plugin + " is not applied, so nothing compiles its output.");
        }
        Map<String, String> protectedDirectories = new LinkedHashMap<>(inputRoots.paths(projectDirectory));
        protectedDirectories.putAll(getProtectedDirectories().get());
        // The producers of the task's own inputs have run, so these are known whatever else is not
        protect(protectedDirectories, "the schema directory ", projectDirectory, getSchemaDirectories());
        protect(protectedDirectories, "the operation directory ", projectDirectory, getOperationDirectories());
        PathValidation.verifyOwnDirectories(spec, projectDirectory, output, resources);
        PathValidation.verifyProjectDirectory(spec, projectDirectory, "output directory", "outputDirectory", output);
        PathValidation.verifyProjectDirectory(spec, projectDirectory, "resources directory", "resourcesDirectory", resources);
        PathValidation.verifyDirectories(spec, projectDirectory, protectedDirectories, "output directory", "outputDirectory", output);
        PathValidation.verifyDirectories(spec, projectDirectory, protectedDirectories, "resources directory", "resourcesDirectory", resources);
    }

    private static void protect(Map<String, String> protectedDirectories, String description, String projectDirectory,
                                FileCollection directories) {
        for (File directory : directories) {
            String path = PathValidation.path(directory);
            protectedDirectories.put(description + PathValidation.shown(projectDirectory, Path.of(path)), path);
        }
    }

    private void deleteGenerated(File directory, String property) {
        List<Path> kept = PathValidation.deleteGeneratedFiles(directory, "resourcesDirectory".equals(property));
        if (!kept.isEmpty()) {
            String names = kept.stream().limit(NAMED_FILES).map(file -> file.toString().replace('\\', '/'))
                    .collect(Collectors.joining(", "));
            if (kept.size() > NAMED_FILES) {
                names += " and " + (kept.size() - NAMED_FILES) + " more";
            }
            getLogger().warn("{} holds files that the plugin did not write. They are kept: {}. Set {} to a directory that only the task "
                    + "writes to.", directory, names, PathValidation.property(getSpecName().get(), property));
        }
    }

    /** Recreates the output directory and runs the generator in an isolated worker. */
    @TaskAction
    public void generate() {
        VersionAlignment.verify(getPluginVersion().get(), getResolvedToolsArtifacts().get());
        List<String> clientOptions = getClientOptionsSetInServerMode().getOrElse(List.of());
        if (!clientOptions.isEmpty()) {
            throw new GradleException("The spec '" + getSpecName().get() + "' sets " + String.join(", ", clientOptions)
                    + ", which needs mode = Mode.CLIENT; the mode is SERVER. Set the mode or remove the client option.");
        }
        File output = getOutputDirectory().get().getAsFile();
        File resources = getResourcesDirectory().get().getAsFile();
        verifyDirectories(output, resources);
        deleteGenerated(output, "outputDirectory");
        deleteGenerated(resources, "resourcesDirectory");
        try {
            Files.createDirectories(output.toPath());
            Files.createDirectories(resources.toPath());
        } catch (IOException e) {
            throw new GradleException("Cannot create the output directories " + output + " and " + resources, e);
        }
        List<File> schemaDirectories = schemaDirectoriesToRead();
        WorkQueue queue = getWorkerExecutor().classLoaderIsolation(spec -> spec.getClasspath().from(getGeneratorClasspath()));
        queue.submit(GenerateAction.class, parameters -> {
            parameters.getSchemaDirectories().setFrom(schemaDirectories);
            parameters.getOperationDirectories().setFrom(new TreeSet<>(getOperationDirectories().getFiles()));
            parameters.getProjectDirectory().set(getProjectLayout().getProjectDirectory());
            parameters.getOutputDirectory().set(getOutputDirectory());
            parameters.getResourcesDirectory().set(getResourcesDirectory());
            parameters.getDependencies().setFrom(stagedDependencyMappings());
            parameters.getModelInterfaceClasspath().setFrom(getModelInterfaceClasspath());
            parameters.getOptions().set(getOptions());
            parameters.getTypeMappingKeys().set(getTypeMappingKeys());
        });
        queue.await();
    }

    /**
     * The configured schema directories that are directories. Each other one is named: in the failure when none is left, else in a
     * warning, because a build may list a directory that is not there.
     */
    private List<File> schemaDirectoriesToRead() {
        Set<File> configured = new TreeSet<>(getSchemaDirectories().getFiles());
        List<File> directories = configured.stream().filter(File::isDirectory).toList();
        Path project = getProjectLayout().getProjectDirectory().getAsFile().toPath();
        List<String> others = configured.stream().filter(file -> !file.isDirectory())
                .map(file -> file.toPath().startsWith(project) ? project.relativize(file.toPath()).toString().replace('\\', '/') : file.toString())
                .toList();
        if (directories.isEmpty()) {
            boolean onlyDefault = others.stream().allMatch("src/main/resources/graphql"::equals);
            throw new GradleException("No GraphQL schema directory found. " + (onlyDefault
                    ? "Put the schema in src/main/resources/graphql or set graphqlTools.schemaDirs."
                    : "None of these is a directory: " + String.join(", ", others) + "."));
        }
        others.forEach(other -> getLogger().warn("The schema directory {} of the spec '{}' is not a directory, so no schema is read from it.",
                other, getSpecName().get()));
        return directories;
    }

    /**
     * Copies the type mappings file of each dependency into a directory that is named after the component, as in
     * {@code org.lib-types-1.0} or {@code project-lib}. The generator reads the directories in the order of their paths and names
     * them in a warning, so the first mapping that wins and the text do not depend on the hash that names a directory of the
     * transform cache.
     */
    private List<File> stagedDependencyMappings() {
        File root = new File(getTemporaryDir(), "dependency-mappings");
        getFileSystemOperations().delete(spec -> spec.delete(root));
        List<Labelled> entries = new ArrayList<>();
        for (Dependency dependency : dependencies()) {
            for (String label : dependency.labels()) {
                entries.add(new Labelled(label, dependency.directory()));
            }
        }
        entries.sort(Comparator.comparing(Labelled::label).thenComparing(entry -> entry.directory().getName()));
        Set<String> used = new HashSet<>();
        List<File> staged = new ArrayList<>();
        for (Labelled entry : entries) {
            Path source = entry.directory().toPath().resolve(MAPPINGS_PATH);
            if (!Files.isRegularFile(source)) {
                continue;
            }
            String name = entry.label();
            for (int n = 2; !used.add(name); n++) {
                name = entry.label() + "-" + n;
            }
            Path target = new File(root, name).toPath().resolve(MAPPINGS_PATH);
            try {
                Files.createDirectories(target.getParent());
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                throw new GradleException("Cannot copy the type mappings of " + name + " from " + source, e);
            }
            staged.add(new File(root, name));
        }
        return staged;
    }

    private List<Dependency> dependencies() {
        List<File> inputs = new ArrayList<>(getDependencyClasspath().getFiles());
        List<String> labels = getDependencyLabels().getOrElse(List.of());
        List<Dependency> dependencies = new ArrayList<>();
        for (int i = 0; i < inputs.size(); i++) {
            List<String> names = labels.size() == inputs.size() ? List.of(labels.get(i).split(LABEL_SEPARATOR)) : List.of(inputs.get(i).getName());
            dependencies.add(new Dependency(names.stream().map(GenerateGraphQLTask::label).toList(), inputs.get(i)));
        }
        return dependencies;
    }

    private static String label(String displayName) {
        return displayName.replaceAll("[^A-Za-z0-9._]+", "-").replaceAll("^-+|-+$", "");
    }

    private record Dependency(List<String> labels, File directory) {
    }

    private record Labelled(String label, File directory) {
    }
}
