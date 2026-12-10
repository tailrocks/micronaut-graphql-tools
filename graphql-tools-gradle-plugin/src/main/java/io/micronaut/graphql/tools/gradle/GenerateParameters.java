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

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.SetProperty;
import org.gradle.workers.WorkParameters;

/**
 * The parameters of {@link GenerateAction}. They hold only types that cross the class loader of the worker: files, a directory and
 * strings. The generator's own types stay inside the worker.
 */
public interface GenerateParameters extends WorkParameters {

    /**
     * The schema directories, in a stable order.
     *
     * @return the schema directories
     */
    ConfigurableFileCollection getSchemaDirectories();

    /**
     * The operation directories of client mode, in a stable order; empty in server mode.
     *
     * @return the operation directories
     */
    ConfigurableFileCollection getOperationDirectories();

    /**
     * The directory that the paths of the operation directories in the diagnostics are relative to, so that two documents of one
     * operation name are told apart by a path that is short. It does not change the generated sources.
     *
     * @return the project directory
     */
    DirectoryProperty getProjectDirectory();

    /**
     * The jars and class directories whose type mappings file the generator reads.
     *
     * @return the dependencies
     */
    ConfigurableFileCollection getDependencies();

    /**
     * The compile class path that the names of the option {@code modelInterfaces} are checked against; empty without the option.
     *
     * @return the class path
     */
    ConfigurableFileCollection getModelInterfaceClasspath();

    /**
     * The directory that receives the generated resources.
     *
     * @return the directory
     */
    DirectoryProperty getResourcesDirectory();

    /**
     * The directory that receives the generated sources.
     *
     * @return the directory
     */
    DirectoryProperty getOutputDirectory();

    /**
     * The options in their string form.
     *
     * @return the options
     */
    MapProperty<String, String> getOptions();

    /**
     * The keys of the {@code typeMappings} property of the spec, which the worker checks against the custom scalars of the schema.
     *
     * @return the keys
     */
    SetProperty<String> getTypeMappingKeys();
}
