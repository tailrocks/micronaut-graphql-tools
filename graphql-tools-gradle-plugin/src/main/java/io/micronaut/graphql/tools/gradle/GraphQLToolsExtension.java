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

import org.gradle.api.Action;
import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;

import javax.inject.Inject;

/**
 * The {@code graphqlTools} extension. {@code codegen { }} creates and configures the spec {@code main}; {@code codegen("name") { }} configures
 * another named spec, which gets its own task and its own output directory.
 *
 * <pre>
 * graphqlTools {
 *     codegen {
 *         packageName = "example"
 *     }
 * }
 * </pre>
 */
public abstract class GraphQLToolsExtension {

    private final NamedDomainObjectContainer<CodegenSpec> codegenSpecs;

    /**
     * Creates the extension with no spec: {@code main} exists once a build configures it.
     *
     * @param objects the object factory of the project
     */
    @Inject
    public GraphQLToolsExtension(ObjectFactory objects) {
        this.codegenSpecs = objects.domainObjectContainer(CodegenSpec.class, name -> {
            PathGuards.checkSpecName(name);
            return objects.newInstance(CodegenSpec.class, name);
        });
    }

    /**
     * Whether the plugin adds the library that the generated code uses to {@code implementation}: {@code micronaut-graphql-tools}
     * for the mode {@code SERVER}, {@code micronaut-graphql-tools-client} for {@code CLIENT}. The default is {@code true}, and
     * {@code false} under the client convention {@code io.micronaut.graphql.tools.client}.
     *
     * @return the property
     */
    public abstract Property<Boolean> getAddRuntimeDependency();

    /**
     * Whether the plugin writes the schema index of the application, {@code META-INF/micronaut-graphql-tools/schema-index.txt}, with the
     * task {@code graphqlSchemaIndex} and adds it to the resources of the main source set. It does so only when a native image plugin
     * ({@code org.graalvm.buildtools.native}, {@code io.micronaut.graalvm} or {@code io.micronaut.application}) is applied to a Java
     * project, and only when the build has no task of that name. The default is {@code true}.
     *
     * @return the property
     */
    public abstract Property<Boolean> getWriteSchemaIndex();

    /**
     * The directories that hold the schema files, read by the generation tasks and by the compile-time checks. A directory that is set replaces the default
     * {@code src/main/resources/graphql}, whichever of {@code from}, {@code setFrom} or assignment sets it.
     *
     * @return the directories
     */
    public abstract ConfigurableFileCollection getSchemaDirs();

    /**
     * All specs by name.
     *
     * @return the container of specs, which is empty until a build configures one
     */
    public NamedDomainObjectContainer<CodegenSpec> getCodegenSpecs() {
        return codegenSpecs;
    }

    /**
     * Configures the spec {@code main}, and creates it on first use.
     *
     * @param action the configuration
     */
    public void codegen(Action<? super CodegenSpec> action) {
        codegen(CodegenSpec.MAIN, action);
    }

    /**
     * Configures a spec, and creates it when it does not exist yet.
     *
     * @param name   the name of the spec
     * @param action the configuration
     */
    public void codegen(String name, Action<? super CodegenSpec> action) {
        PathGuards.checkSpecName(name);
        if (!codegenSpecs.getNames().contains(name)) {
            codegenSpecs.register(name);
        }
        action.execute(codegenSpecs.getByName(name));
    }
}
