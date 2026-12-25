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

import io.micronaut.graphql.tools.gradle.options.BeanConstructor;
import io.micronaut.graphql.tools.gradle.options.Compatibility;
import io.micronaut.graphql.tools.gradle.options.DuplicateTypes;
import io.micronaut.graphql.tools.gradle.options.InputOmission;
import io.micronaut.graphql.tools.gradle.options.InputStyle;
import io.micronaut.graphql.tools.gradle.options.InterfaceAccessors;
import io.micronaut.graphql.tools.gradle.options.Language;
import io.micronaut.graphql.tools.gradle.options.Mode;
import io.micronaut.graphql.tools.gradle.options.ModelFinality;
import io.micronaut.graphql.tools.gradle.options.ModelStyle;
import io.micronaut.graphql.tools.gradle.options.NameConstants;
import io.micronaut.graphql.tools.gradle.options.RootContracts;
import io.micronaut.graphql.tools.gradle.options.SealedAbstractTypes;
import io.micronaut.graphql.tools.gradle.options.TypeContracts;
import org.gradle.api.Action;
import org.gradle.api.Named;
import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Nested;

import javax.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * One code generation: the options of the generator, the schema directories and the output directory. Every option has the name
 * of the component of the generator's {@code Options} record; an option that is not set has the default of the generator, and so does a list option that is empty. An enum
 * option is a property of an enum of {@code io.micronaut.graphql.tools.gradle.options}, for example {@code language = Language.KOTLIN}; the Maven parameters and the generator's
 * option map keep the constant name as a string.
 */
public abstract class CodegenSpec implements Named {

    /** The name of the spec that {@code codegen { }} configures. */
    public static final String MAIN = "main";

    static final List<String> DEFAULT_INCLUDES = List.of("**/*.graphqls", "**/*.graphql");

    static final String DEFAULT_GENERATED_ANNOTATION = "javax.annotation.processing.Generated";

    static final String DEFAULT_NULLABLE_ANNOTATION = "org.jspecify.annotations.Nullable";

    static final String DEFAULT_GROOVY_NULLABLE_ANNOTATION = "io.micronaut.core.annotation.Nullable";

    static final String DEFAULT_CONTRACT_NAME_TEMPLATE = "{Field}{Operation}Resolver";

    static final String DEFAULT_SUBSCRIPTION_RETURN_TYPE = "org.reactivestreams.Publisher";

    static final String RESOLVER_RETURN_PLAIN = "PLAIN";

    static final String RESOLVER_RETURN_COMPLETION_STAGE = "COMPLETION_STAGE";

    private final String name;

    /**
     * Creates the spec.
     *
     * @param name the name of the spec
     */
    @Inject
    public CodegenSpec(String name) {
        this.name = name;
        applyConventions();
    }

    private void applyConventions() {
        getEnabled().convention(true);
        getPublishTypeMappings().convention(true);
        getLanguage().convention(Language.JAVA);
        getCompatibility().convention(Compatibility.NONE);
        getMode().convention(Mode.SERVER);
        getModelPackage().convention("");
        getResolverPackage().convention("");
        getNamesPackage().convention("");
        getGeneratedAnnotation().convention(DEFAULT_GENERATED_ANNOTATION);
        getModelStyle().convention(getCompatibility().map(CodegenSpec::modelStyleOf));
        getSealedAbstractTypes().convention(SealedAbstractTypes.AUTO);
        getInputOmission().convention(InputOmission.NONE);
        getTypeNamePrefix().convention("");
        getTypeNameSuffix().convention("");
        getNullableAnnotation().convention(getLanguage().map(CodegenSpec::nullableAnnotationOf));
        getRootContracts().convention(RootContracts.PER_FIELD);
        getContractNameTemplate().convention(DEFAULT_CONTRACT_NAME_TEMPLATE);
        getTypeContractNameTemplate().convention("");
        getKotlinSuspend().convention(false);
        getSubscriptionReturnType().convention(DEFAULT_SUBSCRIPTION_RETURN_TYPE);
        getResolverReturnType().convention(getCompatibility().map(CodegenSpec::resolverReturnTypeOf));
        getEnvironmentParameter().convention(getCompatibility().map(CodegenSpec::presetOf));
        getThrowsException().convention(getCompatibility().map(CodegenSpec::presetOf));
        getOptionalForNullable().convention(false);
        getTypeContracts().convention(TypeContracts.PER_TYPE);
        getParameterizedFieldResolvers().convention(true);
        getInterfaceContracts().convention(false);
        getTypeMappingsFromDependencies().convention(true);
        getGenerateBindingIndex().convention(false);
        getRefresh().convention(false);
        getWarningsAsErrors().convention(false);
        getBeanConstructor().convention(BeanConstructor.NONE);
        getInputStyle().convention(InputStyle.RECORD);
        getInterfaceAccessors().convention(InterfaceAccessors.FOLLOW_MODEL_STYLE);
        getNameConstants().convention(NameConstants.FIELDS);
        getIncludes().convention(DEFAULT_INCLUDES);
        getCommentsAsDescriptions().convention(false);
        getDuplicateTypes().convention(DuplicateTypes.ERROR);
        getModelFinality().convention(ModelFinality.FINAL);
        getClient().followPreset(getCompatibility());
    }

    private static boolean presetOf(Compatibility compatibility) {
        return compatibility == Compatibility.THIRD_PARTY_CODEGEN;
    }

    private static ModelStyle modelStyleOf(Compatibility compatibility) {
        return presetOf(compatibility) ? ModelStyle.BEAN : ModelStyle.RECORD;
    }

    private static String resolverReturnTypeOf(Compatibility compatibility) {
        return presetOf(compatibility) ? RESOLVER_RETURN_COMPLETION_STAGE : RESOLVER_RETURN_PLAIN;
    }

    private static String nullableAnnotationOf(Language language) {
        return language == Language.GROOVY ? DEFAULT_GROOVY_NULLABLE_ANNOTATION : DEFAULT_NULLABLE_ANNOTATION;
    }

    @Override
    public String getName() {
        return name;
    }

    /**
     * Whether the spec generates. The default is {@code true}. It switches a spec off, for example by a project property: a disabled
     * spec skips its task, adds no source directory and no runtime dependency, and needs no package name. A build with only named
     * specs needs no setting for {@code main}, which exists only when {@code codegen { }} is called.
     *
     * @return the property
     */
    public abstract Property<Boolean> getEnabled();

    /**
     * Whether the type mappings and codegen version files of this spec contribute to the resources of the main source set, so that
     * they are in the jar and the modules that depend on this one read them. The default is {@code true}. The plugin merges the
     * resources of all enabled specs that publish them and fails with both spec names when they map one type to different classes.
     *
     * @return the property
     */
    public abstract Property<Boolean> getPublishTypeMappings();

    /**
     * The directories that hold the schema files of this spec. A directory that is set replaces the default, whichever of {@code from}, {@code setFrom}
     * or assignment sets it. With none set the spec reads {@code graphqlTools.schemaDirs}, which defaults to {@code src/main/resources/graphql}.
     *
     * @return the directories
     */
    public abstract ConfigurableFileCollection getSchemaDirs();

    /**
     * The directory that the task writes the generated sources to, and that is added to the main source set. The task recreates it
     * before every run. The default is {@code build/generated/sources/graphqlTools/<name>}.
     *
     * @return the directory
     */
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * The directory that the task writes the generated resources of this spec to, including its type mappings file
     * {@code META-INF/micronaut-graphql-tools/type-mappings.properties} when it maps types and the codegen version stamp. The plugin
     * merges the resources of publishing specs into the main source set. The task recreates this directory before every run. The
     * default is {@code build/generated/resources/graphqlTools/<name>}.
     *
     * @return the directory
     */
    public abstract DirectoryProperty getResourcesDirectory();

    /**
     * The generated language: {@code JAVA}, {@code KOTLIN} or {@code GROOVY}. The default is {@code JAVA}, also in a Kotlin or Groovy
     * project, which compiles the generated Java together with its own sources. {@code KOTLIN} writes Kotlin sources into the Kotlin source set and {@code GROOVY} Groovy sources into the Groovy source set.
     *
     * @return the property
     */
    public abstract Property<Language> getLanguage();

    /**
     * A preset that changes the defaults of other options: {@code NONE} (the default), {@code THIRD_PARTY_CODEGEN} for
     * {@code modelStyle}, {@code resolverReturnType}, {@code environmentParameter} and {@code throwsException} (mode {@code SERVER}),
     * or {@code GENERATED_TYPES_CLIENT} for {@code client.style}, {@code client.packageLayout}, {@code client.operationPackages},
     * {@code client.unmappedScalars} and {@code client.deprecatedRequiredInputs} (mode {@code CLIENT}). An option that is set wins.
     *
     * @return the property
     */
    public abstract Property<Compatibility> getCompatibility();

    /**
     * {@code SERVER} (the default) or {@code CLIENT}.
     *
     * @return the property
     */
    public abstract Property<Mode> getMode();

    /**
     * The Java package of the generated sources. Required: the generator reports an error when it is empty.
     *
     * @return the property
     */
    public abstract Property<String> getPackageName();

    /**
     * The package of the models; empty derives it from {@code packageName}.
     *
     * @return the property
     */
    public abstract Property<String> getModelPackage();

    /**
     * The package of the resolver contracts; empty derives it from {@code packageName}.
     *
     * @return the property
     */
    public abstract Property<String> getResolverPackage();

    /**
     * The package of the name constants; empty derives it from {@code packageName}.
     *
     * @return the property
     */
    public abstract Property<String> getNamesPackage();

    /**
     * The class name of the {@code @Generated} annotation; empty for none.
     *
     * @return the property
     */
    public abstract Property<String> getGeneratedAnnotation();

    /**
     * {@code RECORD} (the default, {@code BEAN} with the preset {@code THIRD_PARTY_CODEGEN}) or {@code BEAN}.
     *
     * @return the property
     */
    public abstract Property<ModelStyle> getModelStyle();

    /**
     * The selectors of the object types that are generated as non-sealed interfaces: an SDL type name, or a directive name with a leading @ for every object type that applies it.
     *
     * @return the property
     */
    public abstract ListProperty<String> getInterfaceTypes();

    /**
     * {@code FOLLOW_MODEL_STYLE} (the default), {@code FLUENT} or {@code BEAN}: the accessor names of an object type that
     * {@code interfaceTypes} generates as an interface, independent of {@code modelStyle}. {@code FLUENT} writes {@code id()} (and, in
     * Java and Groovy, {@code @AccessorsStyle(readPrefixes = "")}), so that a hand-written record implements the interface while the
     * models stay beans; {@code BEAN} writes {@code getId()}. An SDL interface and a union keep following {@code modelStyle}, and Kotlin
     * declares properties in every case. Server mode only.
     *
     * @return the property
     */
    public abstract Property<InterfaceAccessors> getInterfaceAccessors();

    /**
     * The SDL interface types that are generated as plain interfaces, not sealed, while every other interface and union keeps
     * {@code sealedAbstractTypes}.
     *
     * @return the property
     */
    public abstract ListProperty<String> getOpenInterfaceTypes();

    /**
     * {@code AUTO} (the default) or {@code NEVER}: whether unions and interfaces are sealed interfaces that permit their members.
     *
     * @return the property
     */
    public abstract Property<SealedAbstractTypes> getSealedAbstractTypes();

    /**
     * {@code NONE} (the default) or {@code ARGUMENT_VALUE}: whether a nullable input field is an {@code ArgumentValue}, which tells a
     * left-out field from an explicit {@code null}.
     *
     * @return the property
     */
    public abstract Property<InputOmission> getInputOmission();

    /**
     * The input fields that {@code inputOmission} {@code ARGUMENT_VALUE} applies to, as {@code Type.field} with {@code *} for either part;
     * empty selects every nullable field.
     *
     * @return the property
     */
    public abstract ListProperty<String> getOmissionFields();

    /**
     * The prefix of every generated type name.
     *
     * @return the property
     */
    public abstract Property<String> getTypeNamePrefix();

    /**
     * The suffix of every generated type name.
     *
     * @return the property
     */
    public abstract Property<String> getTypeNameSuffix();

    /**
     * The class name of the annotation on a nullable element; empty for none.
     *
     * @return the property
     */
    public abstract Property<String> getNullableAnnotation();

    /**
     * {@code PER_FIELD} (the default), {@code PER_TYPE} or {@code NONE}: how the resolver contracts of the root types are grouped.
     *
     * @return the property
     */
    public abstract Property<RootContracts> getRootContracts();

    /**
     * The name of a resolver contract, with placeholders; see the generator's {@code Options}.
     *
     * @return the property
     */
    public abstract Property<String> getContractNameTemplate();

    /**
     * The name of a type resolver contract, with placeholders; see the generator's {@code Options}.
     *
     * @return the property
     */
    public abstract Property<String> getTypeContractNameTemplate();

    /**
     * Whether the Kotlin contracts use {@code suspend} functions.
     *
     * @return the property
     */
    public abstract Property<Boolean> getKotlinSuspend();

    /**
     * The class name of the return type of a subscription field.
     *
     * @return the property
     */
    public abstract Property<String> getSubscriptionReturnType();

    /**
     * {@code PLAIN} (the default), {@code COMPLETION_STAGE} or the class name of a generic return type: what a query, mutation or type
     * contract method returns.
     *
     * @return the property
     */
    public abstract Property<String> getResolverReturnType();

    /**
     * The fields whose method returns a {@code CompletionStage} while {@code resolverReturnType} is {@code PLAIN}: an SDL type name,
     * {@code Type.field} or {@code @directive}.
     *
     * @return the property
     */
    public abstract ListProperty<String> getAsyncResolverFields();

    /**
     * Whether every contract method takes the {@code DataFetchingEnvironment} as its last parameter. {@code false} by default.
     *
     * @return the property
     */
    public abstract Property<Boolean> getEnvironmentParameter();

    /**
     * Whether every contract method declares {@code throws Exception}. {@code false} by default, {@code true} with the preset {@code THIRD_PARTY_CODEGEN}.
     *
     * @return the property
     */
    public abstract Property<Boolean> getThrowsException();

    /**
     * Whether a method that returns a nullable type returns an {@code Optional} of it. {@code false} by default.
     *
     * @return the property
     */
    public abstract Property<Boolean> getOptionalForNullable();

    /**
     * The fields whose method returns a {@code DataFetcherResult}: {@code Type.field} wraps the value, {@code Type.field[]} each element
     * of a list.
     *
     * @return the property
     */
    public abstract ListProperty<String> getDataFetcherResultFields();

    /**
     * The annotation that a directive adds to the generated code, keyed by the directive name without {@code @}: the text of an
     * annotation such as {@code com.example.Secured("{{role}}")}, where {@code {{role}}} is the value of the directive argument
     * {@code role}.
     *
     * @return the property
     */
    public abstract MapProperty<String, String> getDirectiveAnnotations();

    /**
     * The identifier that a field or an enum value of the server models gets, keyed by {@code Type.name}: it is how a member named like a
     * keyword of the output language is generated. The member keeps its SDL name through {@code @GraphQLField}.
     *
     * @return the property
     */
    public abstract MapProperty<String, String> getIdentifierMappings();

    /**
     * The {@code DataLoader} parameter of a resolver contract method, keyed by {@code Type.field} with {@code loaderName<Key, Value>} as the
     * value. The method gets the parameter {@code DataLoader<Key, Value> loaderName} after the arguments and before the
     * {@code DataFetchingEnvironment}.
     *
     * @return the property
     */
    public abstract MapProperty<String, String> getDataLoaderParameters();

    /**
     * The annotations that every generated resolver contract gets, as annotation texts without placeholders.
     *
     * @return the property
     */
    public abstract ListProperty<String> getContractAnnotations();

    /**
     * The annotations that every generated enum, interface, union, record and input type gets, as annotation texts without placeholders.
     *
     * @return the property
     */
    public abstract ListProperty<String> getModelAnnotations();

    /**
     * The fully qualified names of interfaces that every generated record, bean, Kotlin class and input type implements, in addition to
     * the ones that the schema implies. A name that resolves on the compile class path of the project, or in the JDK, must be an
     * interface; a name that does not resolve, such as a marker interface of the same module, is left to the compiler. Empty by default.
     *
     * @return the property
     */
    public abstract ListProperty<String> getModelInterfaces();

    /**
     * {@code PER_TYPE} (the default), {@code PER_FIELD} or {@code NONE}: how the resolver contracts of the object types are grouped.
     *
     * @return the property
     */
    public abstract Property<TypeContracts> getTypeContracts();

    /**
     * The fields that a type contract resolves although they have no arguments: an SDL type name, {@code Type.field} or
     * {@code @directive}.
     *
     * @return the property
     */
    public abstract ListProperty<String> getResolverFields();

    /**
     * Whether a field with arguments is a method of a type contract. {@code true} by default.
     *
     * @return the property
     */
    public abstract Property<Boolean> getParameterizedFieldResolvers();

    /**
     * Whether the resolver fields of an interface type are one contract of the interface. {@code false} by default.
     *
     * @return the property
     */
    public abstract Property<Boolean> getInterfaceContracts();

    /**
     * The classes of single fields, keyed by the field coordinate {@code Type.field}, and of object, interface, union, enum and
     * input types, keyed by the type name. A custom scalar is set in {@code scalars}; a key that is a custom scalar of the schema
     * fails the build.
     *
     * @return the property
     */
    public abstract MapProperty<String, String> getTypeMappings();

    /**
     * The custom scalars of client mode, each with its Java class, wire form and codec: {@code scalars { register("Big") { type =
     * "java.lang.Long"; wireForm = ScalarWireForm.STRING } }}. They are the generator's {@code typeMappings.Big},
     * {@code scalarWireForms.Big} and {@code scalarCodecs.Big}.
     *
     * @return the container
     */
    public abstract NamedDomainObjectContainer<ScalarSpec> getScalars();

    /**
     * Configures the custom scalars.
     *
     * @param action the configuration
     */
    public void scalars(Action<? super NamedDomainObjectContainer<ScalarSpec>> action) {
        action.execute(getScalars());
    }

    /**
     * {@code NONE}, {@code TYPES} or {@code FIELDS} (the default).
     *
     * @return the property
     */
    public abstract Property<NameConstants> getNameConstants();

    /**
     * Whether the type mappings in dependency jars selected by the project's compile class path are read. The plugin selects the
     * compile-time variants of {@code implementation} and {@code compileOnly} dependencies, including {@code compileOnlyApi}
     * dependencies exposed through {@code java-library}; project dependencies are selected as jars. A type mapped by one of these
     * dependencies needs no {@code typeMappings} entry. The default is {@code true}; with {@code false} the task does not read the
     * dependencies, and they are not an input of the task.
     *
     * @return the property
     */
    public abstract Property<Boolean> getTypeMappingsFromDependencies();

    /**
     * Whether server code generation emits a schema-bound runtime binding index. The default is {@code false}.
     *
     * @return the property
     */
    public abstract Property<Boolean> getGenerateBindingIndex();

    /**
     * Whether every warning is promoted to an error, so that the generation fails on a warning and writes no file. The default is
     * {@code false}.
     *
     * @return the property
     */
    public abstract Property<Boolean> getWarningsAsErrors();

    /**
     * {@code NONE} (the default) or {@code ALL_ARGS}: whether a bean object model also has a public all-args constructor in schema field
     * order, besides an explicit no-arg constructor. {@code ALL_ARGS} needs {@code modelStyle} {@code BEAN}.
     *
     * @return the property
     */
    public abstract Property<BeanConstructor> getBeanConstructor();

    /**
     * {@code RECORD} (the default) or {@code BEAN}: the shape of an input type. {@code BEAN} is a class with getters and setters in
     * Java and a data class with {@code var} properties in Kotlin.
     *
     * @return the property
     */
    public abstract Property<InputStyle> getInputStyle();

    /**
     * The globs that select the schema files, relative to a schema directory.
     *
     * @return the property
     */
    public abstract ListProperty<String> getIncludes();

    /**
     * The globs that remove schema files from the selection.
     *
     * @return the property
     */
    public abstract ListProperty<String> getExcludes();

    /**
     * Whether comments in the schema become descriptions.
     *
     * @return the property
     */
    public abstract Property<Boolean> getCommentsAsDescriptions();

    /**
     * The most tokens that one schema file may have. Without a value the limit is the default of the SDL parser of graphql-java.
     * A file over the limit fails the generation with an error that names {@code schemaMaxTokens}, and a value that is not
     * positive fails it too.
     *
     * @return the property
     */
    public abstract Property<Integer> getSchemaMaxTokens();

    /**
     * The directory of the reviewed generated sources, relative to the project directory, or unset (the default, off). The build
     * checks the generated files against it, file by file, and fails with a unified diff when one differs. With {@link #getRefresh()}
     * it writes them instead. The directory is an input of the task.
     *
     * @return the property
     */
    public abstract Property<String> getReferenceDirectory();

    /**
     * Whether a refresh rewrites the reference directory instead of checking it: {@code false} (the default) checks, {@code true}
     * rewrites. Needs {@link #getReferenceDirectory()}.
     *
     * @return the property
     */
    public abstract Property<Boolean> getRefresh();

    /**
     * What to do with a type defined in more than one schema file: {@code ERROR} (the default), or {@code MERGE} to merge
     * identical definitions.
     *
     * @return the property
     */
    public abstract Property<DuplicateTypes> getDuplicateTypes();

    /**
     * Whether a generated bean model class can be extended: {@code FINAL} (the default) or {@code OPEN}. {@code OPEN} needs server mode,
     * {@code modelStyle} {@code BEAN} and Java or Kotlin. In Java, a permitted member of a sealed interface is {@code non-sealed} under {@code sealedAbstractTypes} {@code AUTO}. Dropping the modifier is a one-way change for code that extends the model.
     *
     * @return the property
     */
    public abstract Property<ModelFinality> getModelFinality();

    /**
     * The options of client mode: the style and the packages of the generated client, its interface, the operation documents and
     * what to do with an unmapped scalar, a duplicate operation or a deprecated required input. They are the generator's options
     * {@code clientStyle}, {@code operationPackages} and the others, which the generator rejects in server mode; {@code mode} stays
     * a setting of the spec.
     *
     * @return the options of client mode
     */
    @Nested
    public abstract ClientSpec getClient();

    /**
     * Configures the options of client mode.
     *
     * @param action the configuration
     */
    public void client(Action<? super ClientSpec> action) {
        action.execute(getClient());
    }

    /**
     * The options in their string form: the keys of the generator's {@code Options.fromMap}, only for the options that are set.
     *
     * @return the options, in key order
     */
    Map<String, String> toOptionMap() {
        Map<String, String> map = new TreeMap<>();
        Compatibility compatibility = getCompatibility().get();
        put(map, "language", getLanguage(), Language.JAVA);
        put(map, "compatibility", getCompatibility(), Compatibility.NONE);
        put(map, "mode", getMode(), Mode.SERVER);
        put(map, "packageName", getPackageName());
        put(map, "modelPackage", getModelPackage(), "");
        put(map, "resolverPackage", getResolverPackage(), "");
        put(map, "namesPackage", getNamesPackage(), "");
        put(map, "generatedAnnotation", getGeneratedAnnotation(), DEFAULT_GENERATED_ANNOTATION);
        put(map, "modelStyle", getModelStyle(), modelStyleOf(compatibility));
        putList(map, "interfaceTypes", getInterfaceTypes());
        put(map, "interfaceAccessors", getInterfaceAccessors(), InterfaceAccessors.FOLLOW_MODEL_STYLE);
        putList(map, "openInterfaceTypes", getOpenInterfaceTypes());
        put(map, "sealedAbstractTypes", getSealedAbstractTypes(), SealedAbstractTypes.AUTO);
        put(map, "inputOmission", getInputOmission(), InputOmission.NONE);
        putList(map, "omissionFields", getOmissionFields());
        put(map, "typeNamePrefix", getTypeNamePrefix(), "");
        put(map, "typeNameSuffix", getTypeNameSuffix(), "");
        put(map, "nullableAnnotation", getNullableAnnotation(), nullableAnnotationOf(getLanguage().get()));
        put(map, "rootContracts", getRootContracts(), RootContracts.PER_FIELD);
        put(map, "contractNameTemplate", getContractNameTemplate(), DEFAULT_CONTRACT_NAME_TEMPLATE);
        put(map, "typeContractNameTemplate", getTypeContractNameTemplate(), "");
        put(map, "kotlinSuspend", getKotlinSuspend(), false);
        put(map, "subscriptionReturnType", getSubscriptionReturnType(), DEFAULT_SUBSCRIPTION_RETURN_TYPE);
        put(map, "resolverReturnType", getResolverReturnType(), resolverReturnTypeOf(compatibility));
        putList(map, "asyncResolverFields", getAsyncResolverFields());
        put(map, "environmentParameter", getEnvironmentParameter(), presetOf(compatibility));
        put(map, "throwsException", getThrowsException(), presetOf(compatibility));
        put(map, "optionalForNullable", getOptionalForNullable(), false);
        putList(map, "dataFetcherResultFields", getDataFetcherResultFields());
        getDirectiveAnnotations().getOrElse(Map.of()).forEach((key, value) -> map.put("directiveAnnotations." + key, value));
        getIdentifierMappings().getOrElse(Map.of()).forEach((key, value) -> map.put("identifierMappings." + key, value));
        getDataLoaderParameters().getOrElse(Map.of()).forEach((key, value) -> map.put("dataLoaderParameters." + key, value));
        putList(map, "contractAnnotations", getContractAnnotations());
        putList(map, "modelAnnotations", getModelAnnotations());
        putList(map, "modelInterfaces", getModelInterfaces());
        put(map, "typeContracts", getTypeContracts(), TypeContracts.PER_TYPE);
        putList(map, "resolverFields", getResolverFields());
        put(map, "parameterizedFieldResolvers", getParameterizedFieldResolvers(), true);
        put(map, "interfaceContracts", getInterfaceContracts(), false);
        getTypeMappings().getOrElse(Map.of()).forEach((key, value) -> map.put("typeMappings." + key, value));
        for (ScalarSpec scalar : getScalars()) {
            String scalarName = scalar.getName();
            if (scalar.getType().isPresent()) {
                map.put("typeMappings." + scalarName, scalar.getType().get());
            }
            if (scalar.getWireForm().isPresent()) {
                map.put("scalarWireForms." + scalarName, scalar.getWireForm().get().name());
            }
            if (scalar.getCodec().isPresent()) {
                map.put("scalarCodecs." + scalarName, scalar.getCodec().get());
            }
        }
        put(map, "typeMappingsFromDependencies", getTypeMappingsFromDependencies(), true);
        put(map, "generateBindingIndex", getGenerateBindingIndex(), false);
        put(map, "warningsAsErrors", getWarningsAsErrors(), false);
        put(map, "beanConstructor", getBeanConstructor(), BeanConstructor.NONE);
        put(map, "inputStyle", getInputStyle(), InputStyle.RECORD);
        put(map, "referenceDirectory", getReferenceDirectory());
        put(map, "refresh", getRefresh(), false);
        put(map, "nameConstants", getNameConstants(), NameConstants.FIELDS);
        putList(map, "includes", getIncludes(), DEFAULT_INCLUDES);
        putList(map, "excludes", getExcludes());
        put(map, "commentsAsDescriptions", getCommentsAsDescriptions(), false);
        put(map, "duplicateTypes", getDuplicateTypes(), DuplicateTypes.ERROR);
        put(map, "modelFinality", getModelFinality(), ModelFinality.FINAL);
        put(map, "schemaMaxTokens", getSchemaMaxTokens());
        getClient().putInto(map, compatibility);
        return map;
    }

    static void put(Map<String, String> map, String key, Property<?> property) {
        if (property.isPresent()) {
            map.put(key, text(property.get()));
        }
    }

    static void put(Map<String, String> map, String key, Property<?> property, Object defaultValue) {
        if (property.isPresent() && !text(property.get()).equals(text(defaultValue))) {
            map.put(key, text(property.get()));
        }
    }

    private static String text(Object value) {
        return value instanceof Enum<?> constant ? constant.name() : String.valueOf(value);
    }

    static void putList(Map<String, String> map, String key, ListProperty<String> property) {
        putList(map, key, property, List.of());
    }

    static void putList(Map<String, String> map, String key, ListProperty<String> property, List<String> defaultValues) {
        List<String> values = property.get();
        if (!values.isEmpty() && !values.equals(defaultValues)) {
            map.put(key + ".size", String.valueOf(values.size()));
            for (int i = 0; i < values.size(); i++) {
                map.put(key + "." + i, values.get(i));
            }
        }
    }
}
