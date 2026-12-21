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

import org.gradle.api.Project;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskProvider;

import java.io.File;

/**
 * Registers {@code downloadGraphQLSchema}, which downloads the schema of a remote server into the schema directory. Nothing depends on
 * it: it is ordered before the generation tasks, so that {@code gradle downloadGraphQLSchema generateGraphQL} generates from the new
 * file, and a build that does not name it never reads the network.
 */
final class SchemaDownloadWiring {

    static final String TASK_NAME = "downloadGraphQLSchema";

    private static final String DEFAULT_FILE_NAME = "remote-schema.graphqls";

    private SchemaDownloadWiring() {
    }

    static void wire(Project project, GraphQLToolsExtension extension) {
        // the first schema directory, in declaration order, of the spec main, else of the extension, else src/main/resources/graphql,
        // read when the task runs
        Provider<File> defaultFile = project.provider(() -> GraphQLToolsPlugin
                .effectiveSchemaDirs(project, extension, extension.getCodegenSpecs().findByName(CodegenSpec.MAIN)).getFiles().stream()
                .findFirst().map(directory -> new File(directory, DEFAULT_FILE_NAME)).orElseThrow());
        // every task of the type, the registered one and the ones that a build adds for more endpoints
        project.getTasks().withType(DownloadGraphQLSchemaTask.class).configureEach(task -> {
            task.getGeneratorClasspath().from(project.getConfigurations().named(GraphQLToolsPlugin.CODEGEN_CLASSPATH_CONFIGURATION));
            task.getOutputFile().convention(project.getLayout().file(defaultFile));
        });
        TaskProvider<DownloadGraphQLSchemaTask> download = project.getTasks().register(TASK_NAME, DownloadGraphQLSchemaTask.class, task -> {
            task.setGroup("build");
            task.setDescription("Downloads the schema of a remote GraphQL server as SDL; it is not part of any other task.");
        });
        project.getTasks().withType(GenerateGraphQLTask.class).configureEach(generation -> generation.mustRunAfter(download));
    }
}
