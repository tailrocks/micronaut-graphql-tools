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
import io.micronaut.graphql.tools.gradle.internal.MergeTypeMappingsTask;
import io.micronaut.graphql.tools.gradle.internal.PathValidation;
import io.micronaut.graphql.tools.gradle.internal.TypeMappingsTransform;
import io.micronaut.graphql.tools.gradle.internal.ValidateGraphQLPathsTask;
import io.micronaut.graphql.tools.gradle.internal.ValidateMergedGraphQLResourcesTask;
import io.micronaut.graphql.tools.gradle.options.Language;
import io.micronaut.graphql.tools.gradle.options.Mode;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.artifacts.ArtifactCollection;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.ProjectDependency;
import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.artifacts.result.ResolvedArtifactResult;
import org.gradle.api.artifacts.result.ResolvedComponentResult;
import org.gradle.api.artifacts.result.ResolvedVariantResult;
import org.gradle.api.artifacts.type.ArtifactTypeDefinition;
import org.gradle.api.attributes.Attribute;
import org.gradle.api.attributes.Category;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.attributes.Usage;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.Directory;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.SourceDirectorySet;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.TaskProvider;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The plugin {@code io.micronaut.graphql.tools}. It adds the {@code graphqlTools} extension, the configurations that resolve the
 * generator (the bucket {@value #CODEGEN_CONFIGURATION} and the resolvable {@value #CODEGEN_CLASSPATH_CONFIGURATION}), one
 * {@link GenerateGraphQLTask} per {@link CodegenSpec}, wires its sources to the source set of its language, and wires the merged
 * resources to the main resource source set. When the Java plugin is applied, it registers {@code verifyGraphQL} to verify the compiled
 * application and {@code exportGraphQLSchema} to write the bound runtime schema. {@code downloadGraphQLSchema} downloads the schema of a
 * remote server, and no other task depends on it.
 */
public class GraphQLToolsPlugin implements Plugin<Project> {

    /** The id of the plugin. */
    public static final String PLUGIN_ID = "io.micronaut.graphql.tools";

    /** The name of the extension. */
    public static final String EXTENSION_NAME = "graphqlTools";

    /** The name of the bucket configuration that holds the generator dependency. */
    public static final String CODEGEN_CONFIGURATION = "graphqlToolsCodegen";

    /** The name of the resolvable configuration that the generation tasks read the generator classpath from. */
    public static final String CODEGEN_CLASSPATH_CONFIGURATION = "graphqlToolsCodegenClasspath";

    /**
     * The name of the resolvable configuration that holds the jars of the project's compile-time dependencies, whose type mappings
     * the generator reads.
     */
    public static final String DEPENDENCY_CLASSPATH_CONFIGURATION = "graphqlToolsDependencyClasspath";

    static final String GROUP = "io.micronaut.graphql.tools";
    static final String CLIENT_ARTIFACT = "micronaut-graphql-tools-client";

    private static final String DEPENDENCY_RESOURCES_CONFIGURATION = "graphqlToolsDependencyResources";
    private static final String DEPENDENCY_RESOURCE_PROJECTS_CONFIGURATION = "graphqlToolsDependencyResourceProjects";

    private static final String CODEGEN_ARTIFACT = "micronaut-graphql-tools-codegen";
    private static final String RUNTIME_ARTIFACT = "micronaut-graphql-tools";

    @Override
    public void apply(Project project) {
        GraphQLToolsExtension extension = project.getExtensions().create(EXTENSION_NAME, GraphQLToolsExtension.class);
        String version = pluginVersion();
        extension.getAddRuntimeDependency().convention(true);
        extension.getWriteSchemaIndex().convention(true);

        Configuration bucket = project.getConfigurations().dependencyScope(CODEGEN_CONFIGURATION, c ->
                c.setDescription("The dependencies of the GraphQL code generator, which runs in an isolated worker.")).get();
        project.getConfigurations().resolvable(CODEGEN_CLASSPATH_CONFIGURATION, c -> {
            c.setDescription("The class path of the GraphQL code generator.");
            c.extendsFrom(bucket);
            c.getAttributes().attribute(Usage.USAGE_ATTRIBUTE, project.getObjects().named(Usage.class, Usage.JAVA_RUNTIME));
            c.getAttributes().attribute(Category.CATEGORY_ATTRIBUTE, project.getObjects().named(Category.class, Category.LIBRARY));
            c.getAttributes().attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE,
                    project.getObjects().named(LibraryElements.class, LibraryElements.JAR));
        });
        project.getConfigurations().resolvable(DEPENDENCY_CLASSPATH_CONFIGURATION, c ->
                c.setDescription("The compile-time dependencies of the project, as jars, whose type mappings "
                        + "the GraphQL code generator reads."));
        project.getConfigurations().dependencyScope(DEPENDENCY_RESOURCE_PROJECTS_CONFIGURATION, c ->
                c.setDescription("The projects of the compile-time graph, which the resource directories are requested from."));
        project.getConfigurations().resolvable(DEPENDENCY_RESOURCES_CONFIGURATION, c ->
                c.setDescription("The compile-time project dependencies of the project, as resource directories, whose type mappings "
                        + "the GraphQL code generator reads, so that their jars are not built."));
        registerTypeMappingsTransforms(project);
        project.getDependencies().add(CODEGEN_CONFIGURATION, coordinate(CODEGEN_ARTIFACT, version));

        extension.getCodegenSpecs().all(spec -> configure(project, extension, spec));
        PostCompileVerificationWiring.wire(project, version);
        SchemaExportWiring.wire(project);
        SchemaDownloadWiring.wire(project, extension);
        CompileTimeWiring.wire(project, extension);
        SchemaIndexWiring.wire(project, extension);

        project.getPluginManager().withPlugin("java", plugin -> {
            configureDependencyClasspath(project);
            extension.getCodegenSpecs().all(spec -> addRuntimeDependency(project, extension, spec, version));
            configureResourceMerge(project, extension);
        });

        if (project.getState().getExecuted()) {
            configureAfterEvaluation(project, extension);
        } else {
            project.afterEvaluate(evaluated -> evaluated.afterEvaluate(later -> configureAfterEvaluation(later, extension)));
        }
    }

    private static void configureAfterEvaluation(Project project, GraphQLToolsExtension extension) {
        Map<String, String> sourceRoots = PathGuards.sourceRoots(project);
        boolean javaPresent = project.getPluginManager().hasPlugin("java");
        Provider<String> mergedResourcesPath = mergedResourcesDirectory(project)
                .map(directory -> PathGuards.path(directory.getAsFile()));
        extension.getCodegenSpecs().all(spec -> {
            String projectDirectory = PathGuards.path(project.getProjectDir());
            TaskProvider<GenerateGraphQLTask> generationTask = project.getTasks().named(
                    taskName(spec.getName()), GenerateGraphQLTask.class);
            Provider<String> generatedSourcesPath = generatedSourcesPath(generationTask);
            Provider<String> generatedResourcesPath = generatedResourcesPath(generationTask);
            TaskProvider<ValidateGraphQLPathsTask> validationTask = project.getTasks().named(
                    pathValidationTaskName(spec.getName()), ValidateGraphQLPathsTask.class);
            validationTask.configure(task -> {
                task.getSpecEnabled().set(spec.getEnabled());
                task.getSpecName().set(spec.getName());
                task.getProjectDirectory().set(projectDirectory);
                task.getOutputDirectory().set(generatedSourcesPath);
                task.getResourcesDirectory().set(generatedResourcesPath);
                task.getProtectedDirectories().set(sourceRoots);
                registerInputRoots(project, extension, spec, task, task.getInputRoots());
                extension.getCodegenSpecs().all(input -> {
                    if (input != spec) {
                        task.getProtectedDirectories().put("the output directory of the spec '" + input.getName() + "'",
                                input.getOutputDirectory().map(directory -> PathGuards.path(directory.getAsFile())));
                        task.getProtectedDirectories().put("the resources directory of the spec '" + input.getName() + "'",
                                input.getResourcesDirectory().map(directory -> PathGuards.path(directory.getAsFile())));
                        TaskProvider<GenerateGraphQLTask> otherGenerationTask = project.getTasks().named(
                                taskName(input.getName()), GenerateGraphQLTask.class);
                        task.getOtherOutputDirectories().put(
                                "the actual source output directory of the spec '" + input.getName() + "'",
                                generatedSourcesPath(otherGenerationTask));
                        task.getOtherOutputDirectories().put(
                                "the actual resource output directory of the spec '" + input.getName() + "'",
                                generatedResourcesPath(otherGenerationTask));
                    }
                });
            });
            generationTask.configure(task -> registerInputRoots(project, extension, spec, task, task.inputRoots));
        });

        project.getPluginManager().withPlugin("java", plugin -> {
            Map<String, String> additionalRoots = javaPresent ? null : PathGuards.sourceRoots(project);
            AtomicBoolean mergeRootsAttached = new AtomicBoolean();
            extension.getCodegenSpecs().all(spec -> {
                if (mergeRootsAttached.compareAndSet(false, true)) {
                    project.getTasks().named("validateMergedGraphQLResources", ValidateMergedGraphQLResourcesTask.class).configure(task -> {
                        task.getProtectedDirectories().putAll(sourceRoots);
                        if (additionalRoots != null) {
                            task.getProtectedDirectories().putAll(additionalRoots);
                        }
                        registerInputRoots(project, extension, null, task, task.getInputRoots());
                    });
                }
            });
            extension.getCodegenSpecs().all(spec -> {
                TaskProvider<ValidateGraphQLPathsTask> validation = project.getTasks().named(
                        pathValidationTaskName(spec.getName()), ValidateGraphQLPathsTask.class);
                validation.configure(task -> {
                    if (additionalRoots != null) {
                        task.getProtectedDirectories().putAll(additionalRoots);
                    }
                    task.getOtherOutputDirectories().put("the merged GraphQL resources directory", mergedResourcesPath);
                });
            });
            AtomicBoolean resourcesAttached = new AtomicBoolean();
            extension.getCodegenSpecs().all(spec -> {
                if (resourcesAttached.compareAndSet(false, true)) {
                    TaskProvider<MergeTypeMappingsTask> task = project.getTasks().named("mergeGraphQLResources", MergeTypeMappingsTask.class);
                    mainSourceSet(project).getResources().srcDir(project.files(task.flatMap(MergeTypeMappingsTask::getOutputDirectory)).builtBy(task));
                }
            });
            wire(project, extension, Language.JAVA, mainSourceSet(project).getJava());
        });
        project.getPluginManager().withPlugin("groovy", plugin -> {
            wire(project, extension, Language.GROOVY, extensionOf(project, "groovy"));
        });
        project.getPluginManager().withPlugin("org.jetbrains.kotlin.jvm", plugin -> {
            wire(project, extension, Language.KOTLIN, extensionOf(project, "kotlin"));
        });
    }

    private static void configureResourceMerge(Project project, GraphQLToolsExtension extension) {
        AtomicReference<TaskProvider<ValidateMergedGraphQLResourcesTask>> validationTask = new AtomicReference<>();
        AtomicReference<TaskProvider<MergeTypeMappingsTask>> mergeTask = new AtomicReference<>();
        extension.getCodegenSpecs().all(spec -> {
            TaskProvider<GenerateGraphQLTask> generationTask = project.getTasks().named(
                    taskName(spec.getName()), GenerateGraphQLTask.class);
            if (validationTask.get() == null) {
                validationTask.set(registerMergedResourcePathValidationTask(project));
                mergeTask.set(registerResourceMergeTask(project, validationTask.get()));
            }
            wireMergedResourcePaths(validationTask.get(), spec, generationTask);
            wireResources(project, spec, mergeTask.get());
        });
    }

    /**
     * Protects the schema and operation directories of every spec in a check. The check runs after the tasks that write the
     * directories of its own spec, so it can read them. For those of another spec the order is only a preference, because such a
     * task may need what this check comes before, such as the compiled classes of the project.
     */
    private static void registerInputRoots(Project project, GraphQLToolsExtension extension, CodegenSpec owner, Task check,
                                           InputRoots roots) {
        extension.getCodegenSpecs().all(input -> {
            String scope = input == owner ? "" : " of the spec '" + input.getName() + "'";
            FileCollection schemaDirs = effectiveSchemaDirs(project, extension, input);
            FileCollection operationDirs = input.getClient().getOperations().getDirs();
            roots.add("the schema directory" + scope, project.provider(() ->
                    entries(project, schemaDirs, chosenSchemaDirs(project, extension, input))));
            roots.add("the operation directory" + scope, project.provider(() ->
                    entries(project, operationDirs, operationDirs)));
            if (input == owner) {
                check.mustRunAfter(schemaDirs, operationDirs);
            } else {
                check.shouldRunAfter(schemaDirs, operationDirs);
            }
        });
    }

    private static TaskProvider<ValidateMergedGraphQLResourcesTask> registerMergedResourcePathValidationTask(Project project) {
        return project.getTasks().register("validateMergedGraphQLResources", ValidateMergedGraphQLResourcesTask.class, task -> {
            task.setDescription("Checks codegen output paths before merged GraphQL resources are produced.");
            task.setGroup("verification");
            task.getProjectDirectory().set(PathGuards.path(project.getProjectDir()));
            task.getMergedResourcesDirectory().set(mergedResourcesDirectory(project)
                    .map(directory -> PathGuards.path(directory.getAsFile())));
            // Ordering only, never a dependency: the main KSP task, when it is in the graph, writes under build/generated/ksp,
            // which this validation resolves physically, so it must not run at the same time or before the directory exists.
            // Only the main task: a test KSP task consumes the main output and so depends on processResources, which depends
            // on this validation, and ordering the validation after it would be a cycle.
            task.mustRunAfter((Callable<Object>) () -> project.getTasks().matching(other -> other.getName().equals("kspKotlin")));
        });
    }

    private static void wireMergedResourcePaths(TaskProvider<ValidateMergedGraphQLResourcesTask> validationTask,
                                                CodegenSpec spec, TaskProvider<GenerateGraphQLTask> generationTask) {
        Provider<String> generatedSourcesPath = generatedSourcesPath(generationTask);
        Provider<String> generatedResourcesPath = generatedResourcesPath(generationTask);
        validationTask.configure(task -> {
            task.getSpecOutputDirectories().put(spec.getName(),
                    spec.getOutputDirectory().map(directory -> PathGuards.path(directory.getAsFile())));
            task.getSpecResourcesDirectories().put(spec.getName(),
                    spec.getResourcesDirectory().map(directory -> PathGuards.path(directory.getAsFile())));
            task.getGeneratorOutputDirectories().put(spec.getName(), generatedSourcesPath);
            task.getGeneratorResourcesDirectories().put(spec.getName(), generatedResourcesPath);
        });
    }

    /** Reads the generator's actual output without making a validation task depend on that generator. */
    private static Provider<String> generatedSourcesPath(TaskProvider<GenerateGraphQLTask> generationTask) {
        return generationTask.flatMap(task -> task.getOutputDirectory().getLocationOnly())
                .map(directory -> PathGuards.path(directory.getAsFile()));
    }

    /** Reads the generator's actual resources output without making a validation task depend on that generator. */
    private static Provider<String> generatedResourcesPath(TaskProvider<GenerateGraphQLTask> generationTask) {
        return generationTask.flatMap(task -> task.getResourcesDirectory().getLocationOnly())
                .map(directory -> PathGuards.path(directory.getAsFile()));
    }

    /** The whole collection, and each entry of what it was made from, which can be read although another one cannot. */
    private static List<FileCollection> entries(Project project, FileCollection whole, Object source) {
        List<FileCollection> entries = new ArrayList<>();
        entries.add(whole);
        addEntries(project, source, entries);
        return entries;
    }

    private static void addEntries(Project project, Object source, List<FileCollection> entries) {
        if (source instanceof ConfigurableFileCollection collection) {
            collection.getFrom().forEach(entry -> addEntries(project, entry, entries));
        } else if (source instanceof Iterable<?> many && !(source instanceof FileCollection) && !(source instanceof java.nio.file.Path)) {
            many.forEach(entry -> addEntries(project, entry, entries));
        } else if (source instanceof Object[] many) {
            for (Object entry : many) {
                addEntries(project, entry, entries);
            }
        } else {
            entries.add(project.files(source));
        }
    }

    static FileCollection effectiveSchemaDirs(Project project, GraphQLToolsExtension extension, CodegenSpec spec) {
        return project.files((Callable<Object>) () -> chosenSchemaDirs(project, extension, spec));
    }

    private static Object chosenSchemaDirs(Project project, GraphQLToolsExtension extension, CodegenSpec spec) {
        ConfigurableFileCollection specDirs = spec == null ? null : spec.getSchemaDirs();
        ConfigurableFileCollection extensionDirs = extension.getSchemaDirs();
        Directory conventionalDir = project.getLayout().getProjectDirectory().dir("src/main/resources/graphql");
        if (specDirs != null && !specDirs.getFrom().isEmpty()) {
            return specDirs;
        }
        if (!extensionDirs.getFrom().isEmpty()) {
            return extensionDirs;
        }
        return conventionalDir;
    }

    private static void configure(Project project, GraphQLToolsExtension extension, CodegenSpec spec) {
        // The conventions of the options are set by the spec itself; the language default is Java in every project: a Kotlin or Groovy
        // project that keeps it compiles the Java output (mixed compilation).
        spec.getOutputDirectory().convention(project.getLayout().getBuildDirectory().dir("generated/sources/graphqlTools/" + spec.getName()));
        spec.getResourcesDirectory().convention(project.getLayout().getBuildDirectory().dir("generated/resources/graphqlTools/" + spec.getName()));
        project.getTasks().register(taskName(spec.getName()), GenerateGraphQLTask.class, task -> {
            task.setDescription("Generates sources from the GraphQL schema files of the spec '" + spec.getName() + "'.");
            task.setGroup("build");
            Provider<Boolean> enabled = spec.getEnabled();
            task.onlyIf("the spec '" + spec.getName() + "' is enabled", t -> enabled.get());
            task.getSchemaDirectories().from(effectiveSchemaDirs(project, extension, spec));
            task.getOperationDirectories().from(spec.getMode().map(mode ->
                    mode == Mode.CLIENT ? (FileCollection) spec.getClient().getOperations().getDirs() : project.files()));
            task.getOperationDirectoriesConfigured().set(spec.getMode().zip(spec.getClient().getOperations().getDirs().getElements(),
                    (mode, directories) -> mode == Mode.CLIENT && !directories.isEmpty()));
            task.getOptions().set(project.provider(spec::toOptionMap));
            task.getReferenceInput().set(spec.getReferenceDirectory().map(path -> project.getLayout().getProjectDirectory().dir(path))
                    .filter(directory -> directory.getAsFile().isDirectory()));
            task.getClientOptionsSetInServerMode().set(project.provider(() ->
                    spec.getMode().get() == Mode.CLIENT ? List.<String>of()
                    : spec.getClient().setPaths(spec.getCompatibility().get())));
            task.getTypeMappingKeys().set(spec.getTypeMappings().map(Map::keySet).orElse(Set.of()));
            task.getPluginVersion().set(pluginVersion());
            task.getResolvedToolsArtifacts().set(project.provider(() -> VersionAlignment.resolved(project)));
            task.getGeneratorClasspath().from(project.getConfigurations().named(CODEGEN_CLASSPATH_CONFIGURATION));
            task.getDependencyClasspath().from(spec.getTypeMappingsFromDependencies().map(read ->
                    read ? dependencyMappings(project).files() : project.files()));
            task.getModelInterfaceClasspath().from(spec.getModelInterfaces().map(names ->
                    names.isEmpty() ? project.files() : project.getConfigurations().named(JavaPlugin.COMPILE_CLASSPATH_CONFIGURATION_NAME)));
            task.getDependencyLabels().addAll(spec.getTypeMappingsFromDependencies().flatMap(read ->
                    read ? dependencyMappings(project).modules() : project.getObjects().listProperty(String.class)));
            task.getDependencyLabels().addAll(spec.getTypeMappingsFromDependencies().flatMap(read ->
                    read ? dependencyMappings(project).projects() : project.getObjects().listProperty(String.class)));
            task.getOutputDirectory().set(spec.getOutputDirectory());
            task.getResourcesDirectory().set(spec.getResourcesDirectory());
            task.getSpecName().set(spec.getName());
            task.getMissingLanguagePlugin().set(spec.getLanguage().map(language -> {
                String id = PathGuards.missingPlugin(project, language);
                return id == null ? "" : id;
            }));
        });
        TaskProvider<GenerateGraphQLTask> generationTask = project.getTasks().named(taskName(spec.getName()), GenerateGraphQLTask.class);
        TaskProvider<ValidateGraphQLPathsTask> validationTask =
                project.getTasks().register(pathValidationTaskName(spec.getName()), ValidateGraphQLPathsTask.class, task -> {
                    task.setDescription("Checks the output paths of the spec '" + spec.getName() + "'.");
                    task.setGroup("verification");
                    task.getOtherOutputDirectories().convention(Map.of());
                    task.onlyIf("the spec '" + spec.getName() + "' is enabled",
                            candidate -> ((ValidateGraphQLPathsTask) candidate).getSpecEnabled().get());
                });
        generationTask.configure(task -> {
            task.dependsOn(validationTask);
            task.getProtectedDirectories().set(validationTask.flatMap(ValidateGraphQLPathsTask::getProtectedDirectories));
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void configureDependencyClasspath(Project project) {
        Configuration compile = project.getConfigurations().getByName(JavaPlugin.COMPILE_CLASSPATH_CONFIGURATION_NAME);
        project.getConfigurations().named(DEPENDENCY_CLASSPATH_CONFIGURATION, c -> {
            c.extendsFrom(project.getConfigurations().getByName(JavaPlugin.IMPLEMENTATION_CONFIGURATION_NAME),
                    project.getConfigurations().getByName(JavaPlugin.COMPILE_ONLY_CONFIGURATION_NAME));
            // The attributes of compileClasspath include the JVM version, which comes from the Java toolchain: reading a value now would
            // finalize the toolchain while the build is still configuring, so each value is read when the configuration resolves.
            for (Attribute attribute : compile.getAttributes().keySet()) {
                if (!LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE.equals(attribute)) {
                    c.getAttributes().attributeProvider(attribute, project.provider(() -> compile.getAttributes().getAttribute(attribute)));
                }
            }
            // The usage of compileClasspath stays, so runtime-only transitive dependencies are not resolved; only the jar request is set.
            c.getAttributes().attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE,
                    project.getObjects().named(LibraryElements.class, LibraryElements.JAR));
        });
        // A project dependency offers its assembled resources only in the runtime usage, so this configuration asks for it; the view
        // keeps the projects of the compile-time graph, so that a runtime-only project dependency is not read.
        project.getConfigurations().named(DEPENDENCY_RESOURCES_CONFIGURATION, c -> {
            // It does not extend implementation or compileOnly: the runtime usage would then resolve the runtime-only dependencies of every
            // dependency too, and an unresolvable one would fail a build whose compile-time graph resolves.
            c.extendsFrom(project.getConfigurations().getByName(DEPENDENCY_RESOURCE_PROJECTS_CONFIGURATION));
            for (Attribute attribute : compile.getAttributes().keySet()) {
                if (!LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE.equals(attribute) && !Usage.USAGE_ATTRIBUTE.equals(attribute)) {
                    c.getAttributes().attributeProvider(attribute, project.provider(() -> compile.getAttributes().getAttribute(attribute)));
                }
            }
            c.getAttributes().attribute(Usage.USAGE_ATTRIBUTE, project.getObjects().named(Usage.class, Usage.JAVA_RUNTIME));
            c.getAttributes().attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE,
                    project.getObjects().named(LibraryElements.class, LibraryElements.RESOURCES));
            // The resources configuration has only these dependencies: each project of the compile-time graph of this build, as a direct,
            // non-transitive dependency with the capabilities of the variant that the compile-time graph selected (a feature variant has
            // its own). They are added when the configuration resolves, as the compile-time graph is not resolved before.
            project.getConfigurations().getByName(DEPENDENCY_RESOURCE_PROJECTS_CONFIGURATION).withDependencies(dependencies -> {
                Configuration compileDependencies = project.getConfigurations().getByName(DEPENDENCY_CLASSPATH_CONFIGURATION);
                ComponentIdentifier self = compileDependencies.getIncoming().getResolutionResult().getRoot().getId();
                compileProjects(compileDependencies).forEach((id, variants) -> {
                    if (!id.equals(self) && isSameBuild(id, self)) {
                        for (List<String> capabilities : variants) {
                            ProjectDependency dependency = (ProjectDependency) project.getDependencies()
                                    .project(Map.of("path", ((ProjectComponentIdentifier) id).getProjectPath()));
                            dependency.setTransitive(false);
                            if (!capabilities.isEmpty()) {
                                dependency.capabilities(handler -> capabilities.forEach(handler::requireCapability));
                            }
                            dependencies.add(dependency);
                        }
                    }
                });
            });
        });
    }

    private static boolean isSameBuild(ComponentIdentifier id, ComponentIdentifier self) {
        return id instanceof ProjectComponentIdentifier project && self instanceof ProjectComponentIdentifier other
                && project.getBuild().equals(other.getBuild());
    }

    private static void registerTypeMappingsTransforms(Project project) {
        // A jar, a class directory or a resource directory, as the dependency of a file collection or a module gives them.
        for (String type : List.of(ArtifactTypeDefinition.JAR_TYPE, ArtifactTypeDefinition.DIRECTORY_TYPE, "java-classes-directory",
                "java-resources-directory")) {
            project.getDependencies().registerTransform(TypeMappingsTransform.class, transform -> {
                transform.getFrom().attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, type);
                transform.getTo().attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, TypeMappingsTransform.ARTIFACT_TYPE);
            });
        }
    }

    /**
     * The type mappings files of the compile-time dependencies, one directory each: from the jar of a module or a file dependency, and
     * from the resources of a project dependency, whose jar the build then does not make. The views are not lenient, so an
     * unresolvable dependency, a failed transform or a project dependency without a resources variant fails the task as an
     * unresolvable class path does.
     */
    private static Mappings dependencyMappings(Project project) {
        Configuration jars = project.getConfigurations().getByName(DEPENDENCY_CLASSPATH_CONFIGURATION);
        Configuration resources = project.getConfigurations().getByName(DEPENDENCY_RESOURCES_CONFIGURATION);
        // For a file dependency (files(), localGroovy(), gradleApi()) Gradle stores the component filter below in the configuration
        // cache, so it holds a provider of the root component and not the configuration.
        Provider<ComponentIdentifier> self = jars.getIncoming().getResolutionResult().getRootComponent().map(ResolvedComponentResult::getId);
        ArtifactCollection fromJars = jars.getIncoming().artifactView(view -> {
            view.attributes(attributes -> attributes.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, TypeMappingsTransform.ARTIFACT_TYPE));
            // A project of an included build has no resources variant in this build, so its jar is read as a module's is.
            view.componentFilter(id -> !(id instanceof ProjectComponentIdentifier) || !isSameBuild(id, self.get()));
        }).getArtifacts();
        AtomicReference<Set<ComponentIdentifier>> compileProjects = new AtomicReference<>();
        ArtifactCollection fromProjects = resources.getIncoming().artifactView(view -> {
            view.attributes(attributes -> attributes.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, TypeMappingsTransform.ARTIFACT_TYPE));
            view.componentFilter(id -> id instanceof ProjectComponentIdentifier
                    && compileProjects.updateAndGet(known -> known != null ? known : compileProjects(jars).keySet()).contains(id));
        }).getArtifacts();
        return new Mappings(project.files(fromJars.getArtifactFiles(), fromProjects.getArtifactFiles()),
                labels(fromJars), labels(fromProjects));
    }

    /**
     * The labels of the components, one entry for each distinct directory of the artifacts and in their order: Gradle reuses one
     * transform output for artifacts whose mappings file is the same, and the file collection then holds that directory once, so an
     * entry names every component that has the directory, separated by {@link GenerateGraphQLTask#LABEL_SEPARATOR}.
     */
    private static Provider<List<String>> labels(ArtifactCollection artifacts) {
        return artifacts.getResolvedArtifacts().map(set -> {
            Map<File, List<String>> labels = new LinkedHashMap<>();
            for (ResolvedArtifactResult artifact : set) {
                labels.computeIfAbsent(artifact.getFile(), file -> new ArrayList<>())
                        .add(artifact.getId().getComponentIdentifier().getDisplayName());
            }
            return labels.values().stream().map(names -> String.join(GenerateGraphQLTask.LABEL_SEPARATOR, names)).collect(Collectors.toList());
        });
    }

    /**
     * The projects of the compile-time graph, each with the capabilities of every library variant that the graph selected of it: an empty
     * list for the default capability, otherwise the {@code group:name} of the capabilities of a feature variant. A platform has no
     * resources and no variant that matches the request for them, so it is left out.
     */
    private static Map<ComponentIdentifier, List<List<String>>> compileProjects(Configuration compileDependencies) {
        Map<ComponentIdentifier, List<List<String>>> projects = new LinkedHashMap<>();
        for (ResolvedComponentResult component : compileDependencies.getIncoming().getResolutionResult().getAllComponents()) {
            if (!(component.getId() instanceof ProjectComponentIdentifier)) {
                continue;
            }
            List<List<String>> variants = new ArrayList<>();
            for (ResolvedVariantResult variant : component.getVariants()) {
                Category category = variant.getAttributes().getAttribute(Category.CATEGORY_ATTRIBUTE);
                if (category != null && !Category.LIBRARY.equals(category.getName())) {
                    continue;
                }
                List<String> capabilities = variant.getCapabilities().stream()
                        .filter(capability -> !capability.getGroup().equals(component.getModuleVersion().getGroup())
                                || !capability.getName().equals(component.getModuleVersion().getName()))
                        .map(capability -> capability.getGroup() + ":" + capability.getName())
                        .toList();
                if (!variants.contains(capabilities)) {
                    variants.add(capabilities);
                }
            }
            if (!variants.isEmpty()) {
                projects.put(component.getId(), variants);
            }
        }
        return projects;
    }

    private static TaskProvider<MergeTypeMappingsTask> registerResourceMergeTask(
            Project project, TaskProvider<ValidateMergedGraphQLResourcesTask> pathValidationTask) {
        return project.getTasks().register("mergeGraphQLResources", MergeTypeMappingsTask.class, task -> {
            task.setDescription("Merges the type mappings and version stamps of enabled GraphQL codegen specs.");
            task.setGroup("build");
            task.getSpecs().convention(Map.of());
            task.getOutputDirectory().set(mergedResourcesDirectory(project));
            // Keep the actual destination aligned with the path the pre-cleanup validators check.
            task.getOutputDirectory().disallowChanges();
            task.dependsOn(pathValidationTask);
        });
    }

    static Provider<Directory> mergedResourcesDirectory(Project project) {
        return project.getLayout().getBuildDirectory().dir("generated/resources/graphqlTools-module");
    }

    private static void wireResources(Project project, CodegenSpec spec, TaskProvider<MergeTypeMappingsTask> mergeTask) {
        TaskProvider<GenerateGraphQLTask> generationTask = project.getTasks().named(
                taskName(spec.getName()), GenerateGraphQLTask.class);
        Provider<Boolean> publishing = publishes(spec);
        Provider<String> mergedResourcesPath = mergedResourcesDirectory(project)
                .map(directory -> PathGuards.path(directory.getAsFile()));
        Provider<String> specOutputPath = spec.getOutputDirectory().map(directory -> PathGuards.path(directory.getAsFile()));
        Provider<String> specResourcesPath = spec.getResourcesDirectory().map(directory -> PathGuards.path(directory.getAsFile()));
        Provider<String> generatedSourcesPath = generatedSourcesPath(generationTask);
        Provider<String> generatedResourcesPath = generatedResourcesPath(generationTask);
        MergeTypeMappingsTask.SpecResources resources = project.getObjects().newInstance(MergeTypeMappingsTask.SpecResources.class);
        resources.getName().set(spec.getName());
        resources.getPublishes().set(publishing);
        Provider<Boolean> indexing = spec.getEnabled().zip(spec.getGenerateBindingIndex(), (enabled, generate) -> enabled && generate);
        resources.getGeneratesBindingIndex().set(indexing);
        resources.getResourcesDirectory().set(spec.getResourcesDirectory());
        resources.getOutputDirectory().set(spec.getOutputDirectory());
        resources.getGeneratedResourcesDirectory().set(
                generationTask.flatMap(task -> task.getResourcesDirectory().getLocationOnly()));
        resources.getOutputDirectoryOverlaps().set(project.provider(() ->
                overlaps(new File(mergedResourcesPath.get()), new File(specOutputPath.get()))
                        || overlaps(new File(mergedResourcesPath.get()), new File(generatedSourcesPath.get()))));
        resources.getResourcesDirectoryOverlaps().set(project.provider(() ->
                overlaps(new File(mergedResourcesPath.get()), new File(specResourcesPath.get()))
                        || overlaps(new File(mergedResourcesPath.get()), new File(generatedResourcesPath.get()))));
        mergeTask.configure(task -> {
            task.getSpecs().put(spec.getName(), resources);
            Callable<Object> dependency = () -> publishing.get() || indexing.get() ? generationTask : List.of();
            task.dependsOn(dependency);
        });
    }

    private static Provider<Boolean> publishes(CodegenSpec spec) {
        return spec.getEnabled().zip(spec.getPublishTypeMappings(), (enabled, publish) -> enabled && publish);
    }

    private static boolean overlaps(File first, File second) {
        return PathValidation.overlaps(first.toPath(), second.toPath());
    }

    static String taskName(String specName) {
        PathGuards.checkSpecName(specName);
        if (CodegenSpec.MAIN.equals(specName)) {
            return "generateGraphQL";
        }
        return "generate" + specName.substring(0, 1).toUpperCase(Locale.ROOT) + specName.substring(1) + "GraphQL";
    }

    private static String pathValidationTaskName(String specName) {
        String suffix = CodegenSpec.MAIN.equals(specName) ? "" : specName.substring(0, 1).toUpperCase(Locale.ROOT) + specName.substring(1);
        return "validate" + suffix + "GraphQLPaths";
    }

    private static void addRuntimeDependency(Project project, GraphQLToolsExtension extension, CodegenSpec spec, String version) {
        Provider<String> notation = extension.getAddRuntimeDependency().zip(spec.getEnabled(), (add, on) -> add && on).flatMap(add -> {
            if (!add) {
                return project.getProviders().provider(() -> null);
            }
            return spec.getMode().map(mode -> coordinate(mode == Mode.CLIENT ? CLIENT_ARTIFACT : RUNTIME_ARTIFACT, version));
        });
        project.getDependencies().addProvider("implementation", notation);
    }

    static String coordinate(String artifact, String version) {
        return GROUP + ":" + artifact + ":" + version;
    }

    private static SourceSet mainSourceSet(Project project) {
        return project.getExtensions().getByType(JavaPluginExtension.class).getSourceSets().getByName(SourceSet.MAIN_SOURCE_SET_NAME);
    }

    private static SourceDirectorySet extensionOf(Project project, String name) {
        return mainSourceSet(project).getExtensions().findByName(name) instanceof SourceDirectorySet set ? set : null;
    }

    private static void wire(Project project, GraphQLToolsExtension extension, Language language, SourceDirectorySet target) {
        if (target == null) {
            return;
        }
        extension.getCodegenSpecs().all(spec -> {
            TaskProvider<?> task = project.getTasks().named(taskName(spec.getName()));
            Provider<Object> selected = spec.getEnabled().zip(spec.getLanguage(), (on, value) ->
                    on && language == value ? (Object) spec.getOutputDirectory().get().getAsFile() : List.of());
            target.srcDir(project.files(selected).builtBy(task));
        });
    }

    static String pluginVersion() {
        Properties properties = new Properties();
        try (InputStream in = GraphQLToolsPlugin.class.getResourceAsStream("plugin-version.properties")) {
            if (in == null) {
                throw new IllegalStateException("The plugin jar has no plugin-version.properties");
            }
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties.getProperty("version");
    }

    private record Mappings(FileCollection files, Provider<List<String>> modules, Provider<List<String>> projects) {
    }
}
