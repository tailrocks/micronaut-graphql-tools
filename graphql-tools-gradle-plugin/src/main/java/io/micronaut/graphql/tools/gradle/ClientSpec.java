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

import io.micronaut.graphql.tools.gradle.options.Compatibility;
import io.micronaut.graphql.tools.gradle.options.client.ClientPackageLayout;
import io.micronaut.graphql.tools.gradle.options.client.ClientStyle;
import io.micronaut.graphql.tools.gradle.options.client.DeprecatedRequiredInputs;
import io.micronaut.graphql.tools.gradle.options.client.DuplicateOperations;
import io.micronaut.graphql.tools.gradle.options.client.OperationPackages;
import io.micronaut.graphql.tools.gradle.options.client.ScalarCompatibility;
import io.micronaut.graphql.tools.gradle.options.client.UnmappedScalars;
import org.gradle.api.Action;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Nested;

import javax.inject.Inject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The options that only client mode reads, in {@code codegen { client { } }}. Each one is flattened to the generator's option of the
 * same meaning ({@code style} is {@code clientStyle}, {@code operations.dirs} is the operation directories), so the options map of the task
 * and its cache key are the ones of the generator and the Maven goal. The generator rejects them in server mode, and the task fails
 * the build with the path of the option, for example {@code client.style}.
 */
public abstract class ClientSpec {

    static final String DEFAULT_INTERFACE_NAME = "Client";

    /** The generator's option key of each client option that is a string option, with its path in the build script. */
    static final Map<String, String> PATHS = paths();

    /**
     * Creates the options with the defaults of the generator as conventions, except the five that the preset of the spec sets, which
     * {@link #followPreset(Provider)} sets.
     */
    @Inject
    public ClientSpec() {
        getTypePackage().convention("");
        getFragmentPackage().convention("");
        getInterfaceName().convention(DEFAULT_INTERFACE_NAME);
        getId().convention("");
        getSchema().convention("");
        getGenerateInterface().convention(false);
        getGenerateClass().convention(false);
        getClassName().convention("");
        getDuplicateOperations().convention(DuplicateOperations.ERROR);
        getScalarCompatibility().convention(ScalarCompatibility.NONE);
    }

    /**
     * Makes the conventions of the five options that the preset {@code GENERATED_TYPES_CLIENT} of {@code compatibility} sets follow it.
     * The spec calls this once, as the preset is a property of the spec and not of the client block.
     *
     * @param compatibility the preset of the spec
     */
    void followPreset(Provider<Compatibility> compatibility) {
        getStyle().convention(compatibility.map(ClientSpec::styleOf));
        getPackageLayout().convention(compatibility.map(ClientSpec::packageLayoutOf));
        getOperationPackages().convention(compatibility.map(ClientSpec::operationPackagesOf));
        getUnmappedScalars().convention(compatibility.map(ClientSpec::unmappedScalarsOf));
        getDeprecatedRequiredInputs().convention(compatibility.map(ClientSpec::deprecatedRequiredInputsOf));
    }

    private static boolean typesClient(Compatibility compatibility) {
        return compatibility == Compatibility.GENERATED_TYPES_CLIENT;
    }

    private static ClientStyle styleOf(Compatibility compatibility) {
        return typesClient(compatibility) ? ClientStyle.APOLLO_LEGACY : ClientStyle.DEFAULT;
    }

    private static ClientPackageLayout packageLayoutOf(Compatibility compatibility) {
        return typesClient(compatibility) ? ClientPackageLayout.SPLIT : ClientPackageLayout.FLAT;
    }

    private static OperationPackages operationPackagesOf(Compatibility compatibility) {
        return typesClient(compatibility) ? OperationPackages.SOURCE : OperationPackages.MODEL;
    }

    private static UnmappedScalars unmappedScalarsOf(Compatibility compatibility) {
        return typesClient(compatibility) ? UnmappedScalars.OBJECT : UnmappedScalars.ERROR;
    }

    private static DeprecatedRequiredInputs deprecatedRequiredInputsOf(Compatibility compatibility) {
        return typesClient(compatibility) ? DeprecatedRequiredInputs.ALLOW : DeprecatedRequiredInputs.ERROR;
    }

    private static Map<String, String> paths() {
        Map<String, String> paths = new LinkedHashMap<>();
        paths.put("clientStyle", "client.style");
        paths.put("clientPackageLayout", "client.packageLayout");
        paths.put("operationPackages", "client.operationPackages");
        paths.put("typePackage", "client.typePackage");
        paths.put("fragmentPackage", "client.fragmentPackage");
        paths.put("clientInterface", "client.interfaceName");
        paths.put("clientId", "client.id");
        paths.put("clientSchema", "client.schema");
        paths.put("generateInterface", "client.generateInterface");
        paths.put("generateClientClass", "client.generateClass");
        paths.put("clientClass", "client.className");
        paths.put("duplicateOperations", "client.duplicateOperations");
        paths.put("deprecatedRequiredInputs", "client.deprecatedRequiredInputs");
        paths.put("unmappedScalars", "client.unmappedScalars");
        paths.put("scalarCompatibility", "client.scalarCompatibility");
        paths.put("operationIncludes", "client.operations.includes");
        paths.put("operationExcludes", "client.operations.excludes");
        paths.put("operationDirs", "client.operations.dirs");
        return java.util.Collections.unmodifiableMap(paths);
    }

    /**
     * The shapes of the generated client: {@code DEFAULT} (the default) or {@code APOLLO_LEGACY}, the default of the preset
     * {@code GENERATED_TYPES_CLIENT}.
     *
     * @return the property
     */
    public abstract Property<ClientStyle> getStyle();

    /**
     * Where the generated types of an {@code APOLLO_LEGACY} client are written: {@code FLAT} (the default) or {@code SPLIT}, which writes
     * the inputs, the enums and the scalar codecs to {@link #getTypePackage()} and the fragments to {@link #getFragmentPackage()}. {@code SPLIT} is the
     * default of the preset {@code GENERATED_TYPES_CLIENT}.
     *
     * @return the property
     */
    public abstract Property<ClientPackageLayout> getPackageLayout();

    /**
     * The package of the request classes of an {@code APOLLO_LEGACY} client: {@code MODEL} (the default) or {@code SOURCE}, which adds the
     * dotted directory of the operation document, relative to its operation directory. {@code SOURCE} is the default of the preset
     * {@code GENERATED_TYPES_CLIENT}.
     *
     * @return the property
     */
    public abstract Property<OperationPackages> getOperationPackages();

    /**
     * The package of the inputs, enums and scalar codecs of a {@code SPLIT} client. The default is {@code <modelPackage>.type}.
     *
     * @return the property
     */
    public abstract Property<String> getTypePackage();

    /**
     * The package of the fragments of a {@code SPLIT} client. The default is {@code <modelPackage>.fragment}.
     *
     * @return the property
     */
    public abstract Property<String> getFragmentPackage();

    /**
     * The simple name of the generated interface. The default is {@code Client}.
     *
     * @return the property
     */
    public abstract Property<String> getInterfaceName();

    /**
     * The service id or the URL of the server, the {@code id} of the annotation of the generated interface.
     *
     * @return the property
     */
    public abstract Property<String> getId();

    /**
     * The name of the client schema, the {@code schema} of the annotation of the generated interface.
     *
     * @return the property
     */
    public abstract Property<String> getSchema();

    /**
     * Whether client mode also generates a {@code @GraphQLClient} interface with one method for each operation.
     *
     * @return the property
     */
    public abstract Property<Boolean> getGenerateInterface();

    /**
     * Whether client mode also generates a plain class with the same typed methods as the interface, which takes a
     * {@code GraphQLHttpClient} in its constructor, so the client is chosen at run time. It needs no interface.
     *
     * @return the property
     */
    public abstract Property<Boolean> getGenerateClass();

    /**
     * The simple name of the generated client class. The default is the name of the interface and {@code Operations}. It needs
     * {@link #getGenerateClass()}.
     *
     * @return the property
     */
    public abstract Property<String> getClassName();

    /**
     * What to do with an operation defined in more than one operation document: {@code ERROR} (the default), or {@code DEDUPLICATE} to
     * drop identical definitions.
     *
     * @return the property
     */
    public abstract Property<DuplicateOperations> getDuplicateOperations();

    /**
     * What to do with a deprecated required input field or argument: {@code ERROR} (the default), or {@code ALLOW} to pass it with a
     * warning, the default of the preset {@code GENERATED_TYPES_CLIENT}.
     *
     * @return the property
     */
    public abstract Property<DeprecatedRequiredInputs> getDeprecatedRequiredInputs();

    /**
     * What to do with a custom scalar that has no Java class: {@code ERROR} (the default) or {@code OBJECT}, which makes it
     * {@code Object} with a warning, the default of the preset {@code GENERATED_TYPES_CLIENT}.
     *
     * @return the property
     */
    public abstract Property<UnmappedScalars> getUnmappedScalars();

    /**
     * The wire profile of the date and time scalars: {@code NONE} (the default) or {@code GRAPHQL_JAVA_DATETIME}, which reads and writes
     * the text of a server with {@code micronaut.graphql.tools.scalars.compatibility=graphql-java-datetime}. A scalar that sets a
     * {@code wireForm} or a {@code codec} in {@code scalars} keeps it.
     *
     * @return the property
     */
    public abstract Property<ScalarCompatibility> getScalarCompatibility();

    /**
     * The operation documents: their directories and the globs that select them.
     *
     * @return the operation documents
     */
    @Nested
    public abstract OperationsSpec getOperations();

    /**
     * Configures the operation documents.
     *
     * @param action the configuration
     */
    public void operations(Action<? super OperationsSpec> action) {
        action.execute(getOperations());
    }

    /**
     * Puts non-default client options into the generator's options map under the generator's keys. The default of an option that the
     * preset sets is the value of the preset, as the generator resolves it.
     *
     * @param map the generator's options to fill
     * @param compatibility the preset of the spec
     */
    void putInto(Map<String, String> map, Compatibility compatibility) {
        CodegenSpec.put(map, "clientStyle", getStyle(), styleOf(compatibility));
        CodegenSpec.put(map, "clientPackageLayout", getPackageLayout(), packageLayoutOf(compatibility));
        CodegenSpec.put(map, "operationPackages", getOperationPackages(), operationPackagesOf(compatibility));
        CodegenSpec.put(map, "typePackage", getTypePackage(), "");
        CodegenSpec.put(map, "fragmentPackage", getFragmentPackage(), "");
        CodegenSpec.put(map, "clientInterface", getInterfaceName(), DEFAULT_INTERFACE_NAME);
        CodegenSpec.put(map, "clientId", getId(), "");
        CodegenSpec.put(map, "clientSchema", getSchema(), "");
        CodegenSpec.put(map, "generateInterface", getGenerateInterface(), false);
        CodegenSpec.put(map, "generateClientClass", getGenerateClass(), false);
        CodegenSpec.put(map, "clientClass", getClassName(), "");
        CodegenSpec.put(map, "duplicateOperations", getDuplicateOperations(), DuplicateOperations.ERROR);
        CodegenSpec.put(map, "deprecatedRequiredInputs", getDeprecatedRequiredInputs(), deprecatedRequiredInputsOf(compatibility));
        CodegenSpec.put(map, "unmappedScalars", getUnmappedScalars(), unmappedScalarsOf(compatibility));
        CodegenSpec.put(map, "scalarCompatibility", getScalarCompatibility(), ScalarCompatibility.NONE);
        CodegenSpec.putList(map, "operationIncludes", getOperations().getIncludes(), OperationsSpec.DEFAULT_INCLUDES);
        CodegenSpec.putList(map, "operationExcludes", getOperations().getExcludes());
    }

    /**
     * The paths in the build script of the options that are set, in the order of the generator's keys.
     *
     * @param compatibility the preset of the spec
     * @return the paths
     */
    List<String> setPaths(Compatibility compatibility) {
        Map<String, String> options = new java.util.TreeMap<>();
        putInto(options, compatibility);
        List<String> set = new ArrayList<>();
        PATHS.forEach((key, path) -> {
            if (options.containsKey(key) || options.containsKey(key + ".size") || key.equals("operationDirs") && !getOperations().getDirs().isEmpty()) {
                set.add(path);
            }
        });
        return set;
    }
}
