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

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.artifacts.result.ResolvedComponentResult;
import org.gradle.api.artifacts.result.UnresolvedDependencyResult;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The rule that the plugin and every GraphQL tools artifact that the build resolves (the generator, the runtime and client libraries,
 * the processor, the binding) have one version: generated code is compiled against the library of its own version.
 */
final class VersionAlignment {

    private static final String GROUP = "io.micronaut.graphql.tools";
    private static final String KAPT_CLASSPATH_PREFIX = "kaptClasspath_";
    private static final String UNRESOLVED = "unresolved";
    private static final List<String> CONFIGURATIONS = List.of(GraphQLToolsPlugin.CODEGEN_CLASSPATH_CONFIGURATION, "compileClasspath",
            "annotationProcessor", "kspKotlinProcessorClasspath", "kaptClasspath");

    private VersionAlignment() {
    }

    /**
     * The {@code configuration:name:version} of every GraphQL tools component that the configurations of the project resolve, sorted.
     * A requested component that cannot be resolved is {@code configuration:name:version:unresolved}.
     *
     * @param project the project
     * @return the resolved components
     */
    static List<String> resolved(Project project) {
        return resolved(project, CONFIGURATIONS);
    }

    static List<String> runtime(Project project) {
        List<String> configurations = new java.util.ArrayList<>(CONFIGURATIONS);
        configurations.add("runtimeClasspath");
        return resolved(project, configurations);
    }

    private static List<String> resolved(Project project, List<String> configurations) {
        Set<String> components = new TreeSet<>();
        for (String configurationName : configurations) {
            Configuration configuration = project.getConfigurations().findByName(configurationName);
            addResolved(configurationName, configuration, components);
        }
        // Kotlin creates one kapt processor classpath per task, for example `kaptClasspath_kaptKotlin`.
        for (String configurationName : project.getConfigurations().getNames()) {
            if (configurationName.startsWith(KAPT_CLASSPATH_PREFIX)) {
                addResolved(configurationName, project.getConfigurations().findByName(configurationName), components);
            }
        }
        return List.copyOf(components);
    }

    private static void addResolved(String configurationName, Configuration configuration, Set<String> components) {
        if (configuration == null || !configuration.isCanBeResolved()) {
            return;
        }
        for (ResolvedComponentResult component : configuration.getIncoming().getResolutionResult().getAllComponents()) {
            if (component.getModuleVersion() != null && GROUP.equals(component.getModuleVersion().getGroup())) {
                components.add(configurationName + ":" + component.getModuleVersion().getName() + ":" + component.getModuleVersion().getVersion());
            }
        }
        for (var dependency : configuration.getIncoming().getResolutionResult().getAllDependencies()) {
            if (dependency instanceof UnresolvedDependencyResult unresolved
                    && unresolved.getRequested() instanceof ModuleComponentSelector requested
                    && GROUP.equals(requested.getGroup())) {
                components.add(configurationName + ":" + requested.getModule() + ":" + requested.getVersion() + ":" + UNRESOLVED);
            }
        }
    }

    static void verify(String pluginVersion, List<String> resolved) {
        List<String[]> entries = resolved.stream().map(entry -> entry.split(":", 4)).toList();
        List<String[]> unresolved = entries.stream().filter(parts -> parts.length == 4).toList();
        if (!unresolved.isEmpty()) {
            String lines = unresolved.stream().map(parts -> "\n  " + parts[0] + ": " + parts[1] + " " + parts[2]).collect(Collectors.joining());
            String commands = unresolved.stream().map(parts -> "gradle dependencyInsight --configuration " + parts[0] + " --dependency " + parts[1])
                    .collect(Collectors.joining("; "));
            throw new GradleException("The GraphQL tools artifacts of this build could not be resolved:" + lines + "\n"
                    + "No repository of the build holds the requested " + (unresolved.size() == 1 ? "version" : "versions")
                    + ". Find the " + (unresolved.size() == 1 ? "declaration" : "declarations") + " with: " + commands);
        }
        List<String[]> stale = entries.stream().filter(parts -> !pluginVersion.equals(parts[2])).toList();
        if (stale.isEmpty()) {
            return;
        }
        boolean one = stale.size() == 1;
        String lines = stale.stream().map(parts -> "\n  " + parts[0] + ": " + parts[1] + " " + parts[2]).collect(Collectors.joining());
        String commands = stale.stream().map(parts -> "gradle dependencyInsight --configuration " + parts[0] + " --dependency " + parts[1])
                .collect(Collectors.joining("; "));
        throw new GradleException("The GraphQL tools artifacts of this build do not have one version. The plugin " + GraphQLToolsPlugin.PLUGIN_ID
                + " is " + pluginVersion + ", but" + lines + "\n"
                + (one ? "resolves to another version" : "resolve to other versions")
                + ". Import io.micronaut.graphql.tools:micronaut-graphql-tools-bom:" + pluginVersion + " and drop the explicit versions, or use"
                + " the plugin of the version of " + (one ? "that artifact" : "those artifacts") + ". Find the "
                + (one ? "declaration" : "declarations") + " with: " + commands);
    }
}
