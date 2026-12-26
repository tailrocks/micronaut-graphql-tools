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

import io.micronaut.graphql.tools.gradle.internal.WriteSchemaIndexTask;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileSystemLocation;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.TaskProvider;

import java.io.File;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Registers {@code graphqlSchemaIndex} when a native image plugin is applied to a Java project, and adds its output to the resources
 * of the main source set, so that the index is in the jar and in the native image. A native image cannot list a classpath directory,
 * so the runtime reads the index of the schema files instead.
 *
 * <p>The task is registered after the build script is evaluated, and only when no task of that name exists and no resource directory
 * of the main source set holds an index already: a build that kept the hand-written task of the guide, or checks the index in, keeps
 * its own, and the plugin adds no second index next to it. An index that another task writes under another name cannot be seen
 * before it runs, so that build sets {@code graphqlTools.writeSchemaIndex = false}.</p>
 */
final class SchemaIndexWiring {

    static final String TASK_NAME = "graphqlSchemaIndex";

    private static final List<String> NATIVE_PLUGINS = List.of("org.graalvm.buildtools.native", "io.micronaut.graalvm", "io.micronaut.application");

    private SchemaIndexWiring() {
    }

    static void wire(Project project, GraphQLToolsExtension extension) {
        AtomicBoolean scheduled = new AtomicBoolean();
        for (String id : NATIVE_PLUGINS) {
            project.getPluginManager().withPlugin(id, nativePlugin ->
                    project.getPluginManager().withPlugin("java", javaPlugin -> {
                        if (scheduled.compareAndSet(false, true)) {
                            if (project.getState().getExecuted()) {
                                register(project, extension);
                            } else {
                                project.afterEvaluate(evaluated -> register(evaluated, extension));
                            }
                        }
                    }));
        }
    }

    private static void register(Project project, GraphQLToolsExtension extension) {
        if (!extension.getWriteSchemaIndex().get() || project.getTasks().getNames().contains(TASK_NAME)) {
            return;
        }
        SourceSet main = project.getExtensions().getByType(JavaPluginExtension.class).getSourceSets().getByName(SourceSet.MAIN_SOURCE_SET_NAME);
        Path buildDirectory = project.getLayout().getBuildDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        if (main.getResources().getSrcDirs().stream().filter(root -> !root.toPath().toAbsolutePath().normalize().startsWith(buildDirectory))
                .anyMatch(root -> new File(root, WriteSchemaIndexTask.INDEX_PATH).isFile())) {
            // a checked-in index: a second resource directory with the same path would fail processResources on the duplicate. The build
            // directory is left out, because the output of an earlier build must not decide whether the task exists
            return;
        }
        Provider<Directory> outputDirectory = project.getLayout().getBuildDirectory().dir("generated/resources/graphqlSchemaIndex");
        FileCollection schemaDirs = GraphQLToolsPlugin.effectiveSchemaDirs(project, extension, extension.getCodegenSpecs().findByName(CodegenSpec.MAIN));
        // a schema directory can be the output of another task: the value of its elements carries that task, and the configuration
        // cache stores it as it is, so this function holds only values that the cache can store
        File projectDirectory = project.getProjectDir();
        Provider<List<File>> resourceRoots = project.provider(() -> {
            // the resource roots without the index directory itself
            File own = outputDirectory.get().getAsFile();
            return main.getResources().getSrcDirs().stream().filter(root -> !root.equals(own)).toList();
        });
        Provider<Map<String, String>> directories = schemaDirs.getElements().zip(resourceRoots,
                (elements, roots) -> resources(elements, roots, projectDirectory));
        TaskProvider<WriteSchemaIndexTask> task = project.getTasks().register(TASK_NAME, WriteSchemaIndexTask.class, index -> {
            index.setGroup("build");
            index.setDescription("Writes the index of the GraphQL schema files, which a native image reads instead of listing the classpath.");
            index.getProjectDirectory().set(project.getLayout().getProjectDirectory());
            index.getDirectories().set(directories);
            index.getOutputDirectory().set(outputDirectory);
        });
        main.getResources().srcDir(task.flatMap(WriteSchemaIndexTask::getOutputDirectory));
    }

    /** The schema directories below a resource root: the path in the project, and the path in the resource root. */
    private static Map<String, String> resources(Collection<FileSystemLocation> schemaDirs, List<File> resourceRoots, File projectDirectory) {
        Path project = projectDirectory.toPath().toAbsolutePath().normalize();
        List<Path> roots = resourceRoots.stream().map(root -> root.toPath().toAbsolutePath().normalize()).toList();
        Map<String, String> result = new LinkedHashMap<>();
        for (FileSystemLocation schemaDir : schemaDirs) {
            Path path = schemaDir.getAsFile().toPath().toAbsolutePath().normalize();
            for (Path root : roots) {
                if (path.startsWith(root)) {
                    result.put(project.relativize(path).toString().replace(File.separatorChar, '/'),
                            root.relativize(path).toString().replace(File.separatorChar, '/'));
                    break;
                }
            }
        }
        return result;
    }
}
