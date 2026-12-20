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

import io.micronaut.graphql.tools.gradle.options.Mode;
import org.gradle.api.Plugin;
import org.gradle.api.Project;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * The plugin {@code io.micronaut.graphql.tools.client}, the setup of a module that only generates a GraphQL client. It applies
 * {@code java-library} and {@code io.micronaut.graphql.tools}, and then sets what such a module repeats:
 *
 * <ul>
 *   <li>every spec has the mode {@code CLIENT}, and the spec {@code main} exists, so that {@code codegen { }} only needs
 *       {@code packageName};</li>
 *   <li>{@code modelPackage} is {@code packageName} unless it is set;</li>
 *   <li>the client library is an {@code api} dependency, so that the generated types, which name its types, are usable by the modules
 *       that depend on this one, and the BOM of the plugin's version is imported to {@code api} and {@code annotationProcessor}, so that
 *       the artifacts need no version;</li>
 *   <li>no server runtime is added.</li>
 * </ul>
 *
 * <p>The plugin does not add Micronaut Serialization. The application brings it; the plugin only logs a warning that names the
 * processor and the Jackson module when the module does not declare them, because the generated types need the code that the
 * processor writes and the Jackson annotations of the module.</p>
 */
public class ClientConventionPlugin implements Plugin<Project> {

    /** The id of the plugin. */
    public static final String PLUGIN_ID = "io.micronaut.graphql.tools.client";

    static final String SERDE_GROUP = "io.micronaut.serde";

    static final String SERDE_PROCESSOR = "micronaut-serde-processor";

    static final String SERDE_JACKSON = "micronaut-serde-jackson";

    private static final String BOM_ARTIFACT = "micronaut-graphql-tools-bom";
    private static final String API_CONFIGURATION = "api";
    private static final String PROCESSOR_CONFIGURATION = "annotationProcessor";
    private static final List<String> PROCESSOR_CONFIGURATIONS = List.of(PROCESSOR_CONFIGURATION, "kapt", "ksp");
    private static final List<String> COMPILE_CONFIGURATIONS = List.of(API_CONFIGURATION, "implementation", "compileOnly", "runtimeOnly");

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply("java-library");
        project.getPluginManager().apply(GraphQLToolsPlugin.class);
        GraphQLToolsExtension extension = project.getExtensions().getByType(GraphQLToolsExtension.class);

        // the library goes to `api` below, so the plugin's own `implementation` dependency, and its server runtime, are not wanted
        extension.getAddRuntimeDependency().convention(false);
        extension.getCodegenSpecs().configureEach(spec -> {
            spec.getMode().convention(Mode.CLIENT);
            spec.getModelPackage().convention(spec.getPackageName().orElse(""));
        });
        extension.getCodegenSpecs().register(CodegenSpec.MAIN);

        String version = GraphQLToolsPlugin.pluginVersion();
        String bom = GraphQLToolsPlugin.coordinate(BOM_ARTIFACT, version);
        project.getDependencies().add(API_CONFIGURATION, project.getDependencies().platform(bom));
        project.getDependencies().add(PROCESSOR_CONFIGURATION, project.getDependencies().platform(bom));
        project.getDependencies().add(API_CONFIGURATION, GraphQLToolsPlugin.GROUP + ":" + GraphQLToolsPlugin.CLIENT_ARTIFACT);

        if (project.getState().getExecuted()) {
            warnWithoutSerde(project, extension);
        } else {
            // after the actions of other plugins, which may declare the processor when the project is evaluated
            project.afterEvaluate(evaluated -> evaluated.afterEvaluate(later -> warnWithoutSerde(later, extension)));
        }
    }

    private static void warnWithoutSerde(Project project, GraphQLToolsExtension extension) {
        if (extension.getCodegenSpecs().stream().noneMatch(spec -> spec.getEnabled().get())) {
            return;
        }
        List<String> missing = new ArrayList<>();
        if (!declares(project, PROCESSOR_CONFIGURATIONS, SERDE_PROCESSOR::equals)) {
            missing.add(PROCESSOR_CONFIGURATION + "(\"" + SERDE_GROUP + ":" + SERDE_PROCESSOR + "\")");
        }
        if (!declares(project, COMPILE_CONFIGURATIONS, name -> !SERDE_PROCESSOR.equals(name))) {
            missing.add("compileOnly(\"" + SERDE_GROUP + ":" + SERDE_JACKSON + "\")");
        }
        if (missing.isEmpty()) {
            return;
        }
        project.getLogger().warn("The plugin " + PLUGIN_ID + " does not add Micronaut Serialization, and the project '" + project.getPath()
                + "' does not declare it: the generated client types need the code that its processor writes and the Jackson annotations of its"
                + " Jackson module. Add " + String.join(" and ", missing) + ". The application that runs the client brings the implementation,"
                + " " + SERDE_GROUP + ":" + SERDE_JACKSON + ".");
    }

    /** Whether one of the configurations declares a dependency of the Serialization group whose name the filter accepts. */
    private static boolean declares(Project project, List<String> configurations, Predicate<String> name) {
        return configurations.stream()
                .map(configuration -> project.getConfigurations().findByName(configuration))
                .filter(Objects::nonNull)
                .flatMap(configuration -> configuration.getAllDependencies().stream())
                .anyMatch(dependency -> SERDE_GROUP.equals(dependency.getGroup()) && name.test(dependency.getName()));
    }
}
