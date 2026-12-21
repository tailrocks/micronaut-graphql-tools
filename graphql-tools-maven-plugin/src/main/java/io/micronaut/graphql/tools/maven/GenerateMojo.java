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
package io.micronaut.graphql.tools.maven;

import io.micronaut.graphql.tools.codegen.Diagnostic;
import io.micronaut.graphql.tools.codegen.GeneratedFile;
import io.micronaut.graphql.tools.codegen.GeneratedReference;
import io.micronaut.graphql.tools.codegen.GenerationResult;
import io.micronaut.graphql.tools.codegen.GraphQLCodeGenerator;
import io.micronaut.graphql.tools.codegen.Mode;
import io.micronaut.graphql.tools.codegen.Options;
import io.micronaut.graphql.tools.codegen.OptionsResult;
import io.micronaut.graphql.tools.codegen.schema.CodegenVersionFile;
import io.micronaut.graphql.tools.codegen.schema.SchemaFileSelector;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Resource;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugins.annotations.Component;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.DependencyResolutionException;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectDependenciesResolver;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The {@code generate} goal: generates Java, Kotlin or Groovy sources from the GraphQL schema files of a directory.
 *
 * <p>Every generator option is a parameter of the same name and default, and the parameter value is the string form of the option
 * ({@link Options#fromMap(Map)}): an enum is its constant name, a list is a list of child elements, a map is child elements named by
 * key. {@code schemaDirectory}, {@code operationDirectories}, {@code outputDirectory}, {@code publishTypeMappings} and {@code skip}
 * belong to the plugin, as they are not options. The files are
 * written under {@code <outputDirectory>/<language>} ({@code java}, {@code kotlin} or {@code groovy}), and that directory is added to
 * the compile source roots of the project. The type mappings file of the module is written under {@code <outputDirectory>/resources},
 * which is added as a resource root unless {@code publishTypeMappings} is {@code false}. The goal resolves compile dependencies to read
 * their mappings, using the generated resource root of a reactor producer before Maven exposes its compiled artifact. When
 * {@code generateBindingIndex} is enabled, its expected manifest is also written there and remains a resource when mappings are suppressed.</p>
 *
 * <p>The goal binds to {@code generate-sources} by default, but a third-party plugin cannot join the lifecycle mapping of a packaging,
 * so the project declares an {@code <execution>}.</p>
 */
@Mojo(name = "generate", defaultPhase = LifecyclePhase.GENERATE_SOURCES, threadSafe = true)
public class GenerateMojo extends AbstractMojo {

    private static final String PROPERTY = "micronaut.graphql.tools.codegen.";
    private static final String NONE = "none";
    private static final String RESOURCES = "resources";
    private static final String BINDING_INDEX_MANIFESTS = "META-INF/micronaut-graphql-tools/binding-index/**/*.expected";
    private static final String BINDING_INDEX_PREFIX = "META-INF/micronaut-graphql-tools/binding-index/";

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    @Parameter(defaultValue = "${plugin}", readonly = true, required = true)
    private PluginDescriptor plugin;

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private MavenSession session;

    @Component
    private ProjectDependenciesResolver projectDependenciesResolver;

    /** Skips the goal. */
    @Parameter(property = PROPERTY + "skip", defaultValue = "false")
    private boolean skip;

    /** The directory that holds the schema files. */
    @Parameter(property = PROPERTY + "schema.directory", defaultValue = "${project.basedir}/src/main/resources/graphql")
    private File schemaDirectory;

    /**
     * The directories that hold the operation documents of client mode. A directory can be outside the project. The documents are the
     * files that match {@code operationIncludes} and not {@code operationExcludes}, relative to their directory. Without a directory the
     * goal reads the documents from {@code schemaDirectory}. Server mode does not read them.
     */
    @Parameter
    private List<File> operationDirectories;

    /**
     * Whether the resources of the module, the type mappings file and the version stamp {@code codegen.properties}, are resources of the
     * project, so that they are in the jar and the modules that depend on this one read the mappings. An execution that generates one of
     * several clients of a module sets it to {@code false} on all but one execution: a module has one of each file, and the resource roots of the executions would copy it over each other.
     */
    @Parameter(property = PROPERTY + "publish.type.mappings", defaultValue = "true")
    private boolean publishTypeMappings;

    /** The directory that the generated sources are written under, in a subdirectory of the language. */
    @Parameter(property = PROPERTY + "output.directory", defaultValue = "${project.build.directory}/generated-sources/graphql-tools")
    private File outputDirectory;

    /** The language of the generated sources: {@code JAVA}, {@code KOTLIN} or {@code GROOVY}. */
    @Parameter(property = PROPERTY + "language", defaultValue = "JAVA")
    private String language;

    /**
     * A preset that changes the defaults of other options: {@code NONE}, {@code THIRD_PARTY_CODEGEN} (the defaults of {@code modelStyle},
     * {@code resolverReturnType}, {@code environmentParameter} and {@code throwsException}; mode {@code SERVER}) or
     * {@code GENERATED_TYPES_CLIENT} (the defaults of {@code clientStyle}, {@code clientPackageLayout}, {@code operationPackages},
     * {@code unmappedScalars} and {@code deprecatedRequiredInputs}; mode {@code CLIENT}). An option that is set wins.
     */
    @Parameter(property = PROPERTY + "compatibility", defaultValue = "NONE")
    private String compatibility;

    /** What is generated: {@code SERVER} or {@code CLIENT}. */
    @Parameter(property = PROPERTY + "mode", defaultValue = "SERVER")
    private String mode;

    /** The package of the generated sources. Required. */
    @Parameter(property = PROPERTY + "package.name")
    private String packageName;

    /** The package of the model types; empty means {@code <packageName>.model}. */
    @Parameter(property = PROPERTY + "model.package")
    private String modelPackage;

    /** The package of the resolver contracts; empty means {@code <packageName>.resolver}. */
    @Parameter(property = PROPERTY + "resolver.package")
    private String resolverPackage;

    /** The package of the name constants; empty means {@code <packageName>.names}. */
    @Parameter(property = PROPERTY + "names.package")
    private String namesPackage;

    /** The class name of the annotation that marks generated types; {@code none} for no annotation. */
    @Parameter(property = PROPERTY + "generated.annotation", defaultValue = Options.DEFAULT_GENERATED_ANNOTATION)
    private String generatedAnnotation;

    /** The shape of a model type: {@code RECORD} or {@code BEAN}. */
    @Parameter(property = PROPERTY + "model.style")
    private String modelStyle;

    /** The selectors of the object types that are generated as non-sealed interfaces: an SDL type name, or a directive name with a leading @ for every object type that applies it. */
    @Parameter
    private List<String> interfaceTypes;

    /**
     * The accessor names of an object type that {@code interfaceTypes} generates as an interface, independent of {@code modelStyle}:
     * {@code FOLLOW_MODEL_STYLE}, {@code FLUENT} or {@code BEAN}.
     */
    @Parameter(property = PROPERTY + "interface.accessors", defaultValue = "FOLLOW_MODEL_STYLE")
    private String interfaceAccessors;

    /** The SDL interface types that are generated as plain interfaces, not sealed. */
    @Parameter
    private List<String> openInterfaceTypes;

    /** Whether unions and interfaces are sealed interfaces: {@code AUTO} or {@code NEVER}. */
    @Parameter(property = PROPERTY + "sealed.abstract.types", defaultValue = "AUTO")
    private String sealedAbstractTypes;

    /** Whether a nullable input field is an {@code ArgumentValue}: {@code NONE} or {@code ARGUMENT_VALUE}. */
    @Parameter(property = PROPERTY + "input.omission", defaultValue = "NONE")
    private String inputOmission;

    /** The input fields that {@code inputOmission} {@code ARGUMENT_VALUE} applies to, as {@code Type.field}; empty means every nullable field. */
    @Parameter
    private List<String> omissionFields;

    /** A prefix for the name of every generated type. */
    @Parameter(property = PROPERTY + "type.name.prefix")
    private String typeNamePrefix;

    /** A suffix for the name of every generated type. */
    @Parameter(property = PROPERTY + "type.name.suffix")
    private String typeNameSuffix;

    /** The class name of the annotation on a nullable type; the default is {@code org.jspecify.annotations.Nullable} ({@code io.micronaut.core.annotation.Nullable} for Groovy), {@code none} for no annotation. */
    @Parameter(property = PROPERTY + "nullable.annotation")
    private String nullableAnnotation;

    /** How the resolver contracts of the root types are grouped: {@code PER_FIELD}, {@code PER_TYPE} or {@code NONE}. */
    @Parameter(property = PROPERTY + "root.contracts", defaultValue = "PER_FIELD")
    private String rootContracts;

    /** The name of a resolver contract, with the placeholders {@code {Field}} and {@code {Operation}}. */
    @Parameter(property = PROPERTY + "contract.name.template", defaultValue = Options.DEFAULT_CONTRACT_NAME_TEMPLATE)
    private String contractNameTemplate;

    /** The name of a type resolver contract, with the placeholders {@code {Type}} and {@code {Field}}; empty for the default. */
    @Parameter(property = PROPERTY + "type.contract.name.template")
    private String typeContractNameTemplate;

    /** Whether a Kotlin contract method is {@code suspend}. */
    @Parameter(property = PROPERTY + "kotlin.suspend", defaultValue = "false")
    private boolean kotlinSuspend;

    /** The class name of the type that a subscription method returns. */
    @Parameter(property = PROPERTY + "subscription.return.type", defaultValue = Options.DEFAULT_SUBSCRIPTION_RETURN_TYPE)
    private String subscriptionReturnType;

    /** What a query, mutation or type contract method returns: {@code PLAIN}, {@code COMPLETION_STAGE} or the class name of a generic type. */
    @Parameter(property = PROPERTY + "resolver.return.type")
    private String resolverReturnType;

    /** The fields whose method returns a {@code CompletionStage} while {@code resolverReturnType} is {@code PLAIN}. */
    @Parameter
    private List<String> asyncResolverFields;

    /** Whether every contract method takes the {@code DataFetchingEnvironment} as its last parameter. */
    @Parameter(property = PROPERTY + "environment.parameter")
    private Boolean environmentParameter;

    /** Whether every contract method declares {@code throws Exception}. */
    @Parameter(property = PROPERTY + "throws.exception")
    private Boolean throwsException;

    /** Whether a method that returns a nullable type returns an {@code Optional} of it. */
    @Parameter(property = PROPERTY + "optional.for.nullable", defaultValue = "false")
    private boolean optionalForNullable;

    /** The fields whose method returns a {@code DataFetcherResult}: {@code Type.field}, or {@code Type.field[]} for each list element. */
    @Parameter
    private List<String> dataFetcherResultFields;

    /** The annotation that a directive adds, keyed by the directive name without {@code @}; {@code {{argument}}} is a directive argument. */
    @Parameter
    private Map<String, String> directiveAnnotations;

    /** The identifier of a field or an enum value of the server models, keyed by {@code Type.name}; the member keeps its SDL name. */
    @Parameter
    private Map<String, String> identifierMappings;

    /** The {@code DataLoader} parameter of a resolver contract method, keyed by {@code Type.field}, with {@code loaderName<Key, Value>} as the value. */
    @Parameter
    private Map<String, String> dataLoaderParameters;

    /** The annotations that every generated resolver contract gets. */
    @Parameter
    private List<String> contractAnnotations;

    /** The annotations that every generated enum, interface, union, record and input type gets. */
    @Parameter
    private List<String> modelAnnotations;

    /** The fully qualified names of interfaces that every generated record, bean, Kotlin class and input type implements. */
    @Parameter
    private List<String> modelInterfaces;

    /** How the resolver contracts of the object types are grouped: {@code PER_TYPE}, {@code PER_FIELD} or {@code NONE}. */
    @Parameter(property = PROPERTY + "type.contracts", defaultValue = "PER_TYPE")
    private String typeContracts;

    /** The fields that a type contract resolves although they have no arguments: an SDL type name, {@code Type.field} or {@code @directive}. */
    @Parameter
    private List<String> resolverFields;

    /** Whether a field with arguments is a method of a type contract. */
    @Parameter(property = PROPERTY + "parameterized.field.resolvers", defaultValue = "true")
    private boolean parameterizedFieldResolvers;

    /** Whether the resolver fields of an interface type are one contract of the interface. */
    @Parameter(property = PROPERTY + "interface.contracts", defaultValue = "false")
    private boolean interfaceContracts;

    /** The classes of custom scalars and of single fields, keyed by the SDL name or by {@code Type.field}. */
    @Parameter
    private Map<String, String> typeMappings;

    /**
     * The wire form of a custom scalar in client mode, keyed by the SDL name of the scalar: {@code STRING}, {@code NUMBER},
     * {@code NUMBER_OR_STRING}, {@code EPOCH_MILLIS}, {@code EPOCH_SECONDS} or {@code UTC_INSTANT}.
     */
    @Parameter
    private Map<String, String> scalarWireForms;

    /**
     * What client mode does with a custom scalar that has no Java class: {@code ERROR} (the default) or {@code OBJECT}, which makes it
     * {@code Object} with a warning. Without a value the default is {@code ERROR}, or {@code OBJECT} with the preset
     * {@code GENERATED_TYPES_CLIENT}.
     */
    @Parameter(property = PROPERTY + "unmapped.scalars")
    private String unmappedScalars;

    /**
     * The wire profile of the date and time scalars in client mode: {@code NONE} (the default) or {@code GRAPHQL_JAVA_DATETIME}, which
     * reads and writes the text of a server with {@code micronaut.graphql.tools.scalars.compatibility=graphql-java-datetime}.
     */
    @Parameter(property = PROPERTY + "scalar.compatibility", defaultValue = "NONE")
    private String scalarCompatibility;

    /**
     * The codec class of a custom scalar in client mode, keyed by the SDL name of the scalar: the qualified name of a
     * {@code ScalarCodec} subclass with a public constructor without parameters. It replaces the generated wire codec.
     */
    @Parameter
    private Map<String, String> scalarCodecs;

    /**
     * Whether the type mappings file of each compile dependency is read. For an uncompiled reactor producer, the goal gives the
     * generator its registered resource root so a mapped type needs no {@code typeMappings} entry at {@code generate-sources}.
     */
    @Parameter(property = PROPERTY + "type.mappings.from.dependencies", defaultValue = "true")
    private boolean typeMappingsFromDependencies;

    /** Whether server code generation emits a schema-bound runtime binding index. */
    @Parameter(property = PROPERTY + "generate.binding.index", defaultValue = "false")
    private boolean generateBindingIndex;

    /** Whether every warning is promoted to an error, so that the generation fails on a warning and writes no file. */
    @Parameter(property = PROPERTY + "warnings.as.errors", defaultValue = "false")
    private boolean warningsAsErrors;

    /** Whether a bean object model has an all-args constructor: {@code NONE} or {@code ALL_ARGS}. */
    @Parameter(property = PROPERTY + "bean.constructor", defaultValue = "NONE")
    private String beanConstructor;

    /** The shape of an input type: {@code RECORD} or {@code BEAN}. */
    @Parameter(property = PROPERTY + "input.style", defaultValue = "RECORD")
    private String inputStyle;

    /**
     * The reviewed generated sources, relative to the project base directory, or unset (the default, off). The build checks the generated
     * files against it, file by file, and fails with a unified diff when one differs. With {@code refresh} it writes them instead.
     */
    @Parameter(property = PROPERTY + "reference.directory")
    private String referenceDirectory;

    /** Whether a refresh rewrites the reference directory instead of checking it; needs {@code referenceDirectory}. */
    @Parameter(property = PROPERTY + "refresh", defaultValue = "false")
    private boolean refresh;

    /** Which name constants are generated: {@code NONE}, {@code TYPES} or {@code FIELDS}. */
    @Parameter(property = PROPERTY + "name.constants", defaultValue = "FIELDS")
    private String nameConstants;

    /** The globs that select the schema files, relative to {@code schemaDirectory}. */
    @Parameter(property = PROPERTY + "includes", defaultValue = "**/*.graphqls,**/*.graphql")
    private List<String> includes;

    /** The globs that remove schema files from the selection. */
    @Parameter(property = PROPERTY + "excludes")
    private List<String> excludes;

    /**
     * Whether {@code #} comment lines before a definition are its description. The runtime serves them as its
     * description unless {@code micronaut.graphql.tools.schema.comment-descriptions} is {@code none}; set true so that
     * generated docs carry the text that the default {@code raw} serves.
     */
    @Parameter(property = PROPERTY + "comments.as.descriptions", defaultValue = "false")
    private boolean commentsAsDescriptions;

    /** The globs that select the operation documents of client mode, relative to the directory that holds them. */
    @Parameter(property = PROPERTY + "operation.includes", defaultValue = "**/*.graphql")
    private List<String> operationIncludes;

    /** The globs that remove operation documents from the selection. */
    @Parameter(property = PROPERTY + "operation.excludes")
    private List<String> operationExcludes;

    /** Whether client mode also generates a {@code @GraphQLClient} interface with one method for each operation. */
    @Parameter(property = PROPERTY + "generate.interface", defaultValue = "false")
    private boolean generateInterface;

    /** Whether client mode also generates a plain class with the typed methods of the interface, over a {@code GraphQLHttpClient} that its constructor takes. */
    @Parameter(property = PROPERTY + "generate.client.class", defaultValue = "false")
    private boolean generateClientClass;

    /** The simple name of the generated client class. Empty: the name of the interface and {@code Operations}. */
    @Parameter(property = PROPERTY + "client.class")
    private String clientClass;

    /**
     * The shapes of the generated client: {@code DEFAULT} or {@code APOLLO_LEGACY}. Client mode only. Without a value the default is
     * {@code DEFAULT}, or {@code APOLLO_LEGACY} with the preset {@code GENERATED_TYPES_CLIENT}.
     */
    @Parameter(property = PROPERTY + "client.style")
    private String clientStyle;

    /**
     * Where the generated types of an {@code APOLLO_LEGACY} client are written: {@code FLAT} or {@code SPLIT}. Without a value the default
     * is {@code FLAT}, or {@code SPLIT} with the preset {@code GENERATED_TYPES_CLIENT}.
     */
    @Parameter(property = PROPERTY + "client.package.layout")
    private String clientPackageLayout;

    /**
     * The package of the request classes of an {@code APOLLO_LEGACY} client: {@code MODEL} or {@code SOURCE}. Without a value the default
     * is {@code MODEL}, or {@code SOURCE} with the preset {@code GENERATED_TYPES_CLIENT}.
     */
    @Parameter(property = PROPERTY + "operation.packages")
    private String operationPackages;

    /** The package of the inputs, enums and scalar codecs of a {@code SPLIT} client. The default is {@code <modelPackage>.type}. */
    @Parameter(property = PROPERTY + "type.package")
    private String typePackage;

    /** The package of the fragments of a {@code SPLIT} client. The default is {@code <modelPackage>.fragment}. */
    @Parameter(property = PROPERTY + "fragment.package")
    private String fragmentPackage;

    /** The simple name of the generated interface. */
    @Parameter(property = PROPERTY + "client.interface", defaultValue = Options.DEFAULT_CLIENT_INTERFACE)
    private String clientInterface;

    /** The service id or the URL of the server, the {@code id} of the annotation of the generated interface. */
    @Parameter(property = PROPERTY + "client.id")
    private String clientId;

    /** The name of the client schema, the {@code schema} of the annotation of the generated interface. */
    @Parameter(property = PROPERTY + "client.schema")
    private String clientSchema;

    /** Whether a generated bean model class can be extended: {@code FINAL} or {@code OPEN}. {@code OPEN} needs mode {@code SERVER}, {@code modelStyle} {@code BEAN} and language {@code JAVA} or {@code KOTLIN}. In Java, a permitted member of a sealed interface is {@code non-sealed} under {@code sealedAbstractTypes} {@code AUTO}. */
    @Parameter(property = PROPERTY + "model.finality", defaultValue = "FINAL")
    private String modelFinality;

    /** What to do with a type defined in more than one schema file: {@code ERROR} or {@code MERGE}. */
    @Parameter(property = PROPERTY + "duplicate.types", defaultValue = "ERROR")
    private String duplicateTypes;

    /** What to do with an operation defined in more than one operation document: {@code ERROR} or {@code DEDUPLICATE}. */
    @Parameter(property = PROPERTY + "duplicate.operations", defaultValue = "ERROR")
    private String duplicateOperations;

    /**
     * What to do with a deprecated required input: {@code ERROR} or {@code ALLOW}. Without a value the default is {@code ERROR}, or
     * {@code ALLOW} with the preset {@code GENERATED_TYPES_CLIENT}.
     */
    @Parameter(property = PROPERTY + "deprecated.required.inputs")
    private String deprecatedRequiredInputs;

    /** The most tokens that one schema file may have; unset is the default limit of the SDL parser of graphql-java. */
    @Parameter(property = PROPERTY + "schema.max.tokens")
    private Integer schemaMaxTokens;

    /**
     * Creates the mojo. Maven instantiates it and sets the parameters.
     */
    public GenerateMojo() {
    }

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        Path outputRoot = outputDirectory.toPath().toAbsolutePath().normalize();
        if (skip) {
            getLog().info("GraphQL code generation is skipped.");
            return;
        }
        Options options = options();
        List<Diagnostic> validation = options.validate();
        report(validation);
        if (validation.stream().anyMatch(Diagnostic::isError)) {
            throw new MojoFailureException("The configuration of the goal is invalid; the options are logged above.");
        }
        Path schemaRoot = schemaDirectory.toPath();
        if (!schemaRoot.toFile().isDirectory()) {
            throw new MojoFailureException("The schema directory " + schemaRoot + " does not exist. Set schemaDirectory, or skip the goal.");
        }
        String languageDirectory = options.language().name().toLowerCase(Locale.ROOT);
        project.addCompileSourceRoot(outputRoot.resolve(languageDirectory).toString());
        if (publishTypeMappings || generateBindingIndex) {
            Resource resources = new Resource();
            resources.setDirectory(outputRoot.resolve(RESOURCES).toString());
            if (!publishTypeMappings) {
                resources.setIncludes(List.of(BINDING_INDEX_MANIFESTS));
            }
            project.addResource(resources);
        }
        List<Path> dependencies = typeMappingsFromDependencies ? dependencyPaths() : List.of();
        // The names of modelInterfaces are checked against the compile class path; without the option nothing more is resolved.
        List<Path> interfaceClasspath = options.modelInterfaces().isEmpty() ? List.of()
                : typeMappingsFromDependencies ? dependencies : dependencyPaths();

        Map<String, Path> operationRoots = options.mode() == Mode.CLIENT ? operationRoots(schemaRoot) : Map.of();
        CodegenStamps.Earlier earlierStamps = publishTypeMappings ? CodegenStamps.earlier(project, outputRoot.resolve(RESOURCES)) : null;
        List<Path> schemaFiles;
        String fingerprint;
        try {
            schemaFiles = SchemaFileSelector.select(schemaRoot, options.includes(), options.excludes());
            Map<String, String> fingerprinted = new TreeMap<>(options.toMap());
            fingerprinted.put("publishTypeMappings", Boolean.toString(publishTypeMappings));
            if (earlierStamps != null) {
                // the stamp of this execution holds the packages of the earlier ones, so a change of theirs regenerates it
                fingerprinted.put("earlierStamps", earlierStamps.fingerprint());
            }
            if (options.referenceDirectory() != null && !options.refresh()) {
                // a changed reference file changes the fingerprint, so the check runs again; a refresh writes the files and needs no digest
                fingerprinted.put("referenceDigest", referenceDigest(options));
            }
            // a directory that does not exist is an error of the generator, so it must change the fingerprint and never pass as up to date
            fingerprinted.put("missingOperationDirectories", operationRoots.entrySet().stream()
                    .filter(root -> !root.getValue().toFile().isDirectory()).map(Map.Entry::getKey).toList().toString());
            fingerprint = GeneratedSources.fingerprint(generatorVersion(), fingerprinted, schemaRoot, schemaFiles, dependencies,
                    operationDocuments(operationRoots, options));
        } catch (UncheckedIOException e) {
            String message = "[" + Diagnostic.SCHEMA_FILE_UNREADABLE + "] A schema file cannot be read: " + e.getCause().getMessage();
            getLog().error(message);
            throw new MojoFailureException(message, e);
        }
        // the names of modelInterfaces are resolved by the generator on every run: an in-place change of a class is not in the fingerprint
        if (options.modelInterfaces().isEmpty() && !options.refresh() && GeneratedSources.isUpToDate(outputRoot, fingerprint)) {
            getLog().info("The generated GraphQL sources in " + outputRoot + " are up to date, skipped.");
            registerMappingOutput(outputRoot);
            return;
        }
        if (schemaFiles.isEmpty()) {
            getLog().warn("No schema file in " + schemaRoot + " matches the includes " + options.includes() + ".");
            if (options.referenceDirectory() != null) {
                referenceCheck(options, List.of());
            }
            reconcile(outputRoot, fingerprint, Map.of());
            registerMappingOutput(outputRoot);
            return;
        }

        GraphQLCodeGenerator.Builder builder = GraphQLCodeGenerator.builder()
                .withSchemaFiles(schemaFiles)
                .withOutputDirectory(outputRoot.resolve(languageDirectory))
                .withDependencies(dependencies)
                .withOptions(options);
        if (options.mode() == Mode.CLIENT) {
            builder.withOperationDirectories(operationRoots);
        }
        GenerationResult result;
        try (URLClassLoader classes = new URLClassLoader(interfaceClasspath.stream().map(GenerateMojo::url).toArray(URL[]::new),
                ClassLoader.getPlatformClassLoader())) {
            result = builder.withModelInterfaceClasses(classes).build().generate();
        } catch (IOException e) {
            throw new MojoExecutionException("The compile class path of the project cannot be closed: " + e.getMessage(), e);
        }
        report(result.diagnostics().stream().filter(diagnostic -> !validation.contains(diagnostic)).toList());
        if (result.hasErrors()) {
            throw new MojoFailureException("The GraphQL code generation failed with " + result.diagnostics().stream().filter(Diagnostic::isError).count()
                    + " error(s); they are logged above.");
        }
        if (options.referenceDirectory() != null) {
            referenceCheck(options, result.files());
        }
        Map<String, String> files = new LinkedHashMap<>();
        for (GeneratedFile file : result.files()) {
            boolean bindingIndexManifest = file.path().startsWith(BINDING_INDEX_PREFIX)
                    && file.path().endsWith("/binding-index.expected");
            if (file.isResource() && !publishTypeMappings && !(generateBindingIndex && bindingIndexManifest)) {
                continue;
            }
            GeneratedFile written = earlierStamps != null && CodegenVersionFile.PATH.equals(file.path())
                    ? CodegenStamps.union(file, earlierStamps) : file;
            files.put((file.isResource() ? RESOURCES : languageDirectory) + "/" + file.path(), written.content());
        }
        reconcile(outputRoot, fingerprint, files);
        registerMappingOutput(outputRoot);
    }

    private String referenceDigest(Options options) throws MojoFailureException {
        try {
            return GeneratedReference.digest(project.getBasedir().toPath(), referencePath(options));
        } catch (IllegalArgumentException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
    }

    private Path referencePath(Options options) {
        return project.getBasedir().toPath().resolve(options.referenceDirectory()).toAbsolutePath().normalize();
    }

    /**
     * Checks the generated files against the reference directory, or rewrites it when {@code refresh} is set. A difference fails the goal
     * with the missing and extra files and the unified diff of the first differing file.
     */
    private void referenceCheck(Options options, List<GeneratedFile> generated) throws MojoFailureException {
        Path reference = referencePath(options);
        GeneratedReference.Check check;
        try {
            if (options.refresh()) {
                GeneratedReference.refresh(project.getBasedir().toPath(), reference, generated);
                return;
            }
            check = GeneratedReference.check(project.getBasedir().toPath(), reference, generated);
        } catch (IllegalArgumentException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
        if (!check.passed()) {
            StringBuilder message = new StringBuilder("The generated sources differ from the reference directory " + reference + ".");
            check.missing().forEach(path -> message.append("\nMissing generated file ").append(path).append(" (the reference has it)"));
            check.extra().forEach(path -> message.append("\nExtra generated file ").append(path).append(" (no reference file)"));
            if (check.unifiedDiff() != null) {
                message.append('\n').append(check.unifiedDiff());
            }
            message.append("\nReview the differences, then set refresh to true once to rewrite the reference directory.");
            throw new MojoFailureException(message.toString());
        }
    }

    private static URL url(Path path) {
        try {
            return path.toUri().toURL();
        } catch (MalformedURLException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void registerMappingOutput(Path outputRoot) {
        if (publishTypeMappings) {
            MavenDependencies.registerMappingOutput(project, outputRoot.resolve(RESOURCES));
            CodegenStamps.register(project, outputRoot.resolve(RESOURCES));
        }
    }

    /**
     * The operation directories by label, the path of the directory relative to the project directory, so that a diagnostic that names two
     * documents of one operation shows paths that the pom also shows. Without a configured directory it is the schema directory.
     */
    private Map<String, Path> operationRoots(Path schemaRoot) {
        List<Path> roots = operationDirectories == null || operationDirectories.isEmpty() ? List.of(schemaRoot)
                : operationDirectories.stream().map(File::toPath).toList();
        Path base = project.getBasedir() != null ? project.getBasedir().toPath().toAbsolutePath().normalize() : null;
        Map<String, Path> labelled = new TreeMap<>();
        for (Path root : roots) {
            Path absolute = root.toAbsolutePath().normalize();
            labelled.put(label(base, absolute), absolute);
        }
        return labelled;
    }

    private static String label(Path base, Path root) {
        try {
            return (base == null ? root : base.relativize(root)).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            return root.toString().replace('\\', '/');
        }
    }

    /** The documents that the generator reads, by their path as it shows it, for the fingerprint; a missing directory has none. */
    private static Map<String, Path> operationDocuments(Map<String, Path> roots, Options options) {
        Map<String, Path> documents = new TreeMap<>();
        roots.forEach((label, root) -> {
            if (root.toFile().isDirectory()) {
                for (Path file : SchemaFileSelector.select(root, options.operationIncludes(), options.operationExcludes())) {
                    String relative = root.relativize(file).toString().replace('\\', '/');
                    documents.put(label.isEmpty() ? relative : label + "/" + relative, file);
                }
            }
        });
        return documents;
    }

    private List<Path> dependencyPaths() throws MojoExecutionException {
        try {
            return MavenDependencies.resolve(project, session, projectDependenciesResolver);
        } catch (DependencyResolutionException e) {
            throw new MojoExecutionException("The compile class path of the project cannot be resolved: " + e.getMessage(), e);
        }
    }

    private void reconcile(Path outputRoot, String fingerprint, Map<String, String> files) throws MojoExecutionException {
        try {
            GeneratedSources.Outcome outcome = GeneratedSources.reconcile(outputRoot, fingerprint, files);
            getLog().info("Generated GraphQL sources in " + outputRoot + ": " + outcome.written() + " written, "
                    + outcome.unchanged() + " unchanged, " + outcome.deleted() + " deleted.");
        } catch (IOException | RuntimeException e) {
            throw new MojoExecutionException("The generated sources cannot be written under " + outputRoot + ": " + e.getMessage(), e);
        }
    }

    /**
     * The options of the configuration, read through their string form. An option that the configuration leaves out has its default.
     *
     * @return the options
     * @throws MojoFailureException when a value is not valid; the diagnostics are logged
     */
    Options options() throws MojoFailureException {
        OptionsResult result = Options.fromMap(optionMap());
        report(result.diagnostics());
        if (result.hasErrors()) {
            throw new MojoFailureException("The configuration of the goal is invalid; the options are logged above.");
        }
        return result.options();
    }

    /**
     * The string form of the option parameters; a parameter that is not set is absent, so the option keeps its default, which the preset of {@code compatibility} may set.
     *
     * @return the string form, as {@link Options#fromMap(Map)} reads it
     */
    Map<String, String> optionMap() {
        Map<String, String> map = new LinkedHashMap<>();
        put(map, "language", language);
        put(map, "compatibility", compatibility);
        put(map, "mode", mode);
        put(map, "packageName", packageName);
        put(map, "modelPackage", modelPackage);
        put(map, "resolverPackage", resolverPackage);
        put(map, "namesPackage", namesPackage);
        putClassName(map, "generatedAnnotation", generatedAnnotation);
        put(map, "modelStyle", modelStyle);
        putList(map, "interfaceTypes", interfaceTypes);
        put(map, "interfaceAccessors", interfaceAccessors);
        putList(map, "openInterfaceTypes", openInterfaceTypes);
        put(map, "sealedAbstractTypes", sealedAbstractTypes);
        put(map, "inputOmission", inputOmission);
        putList(map, "omissionFields", omissionFields);
        put(map, "typeNamePrefix", typeNamePrefix);
        put(map, "typeNameSuffix", typeNameSuffix);
        putClassName(map, "nullableAnnotation", nullableAnnotation);
        put(map, "rootContracts", rootContracts);
        put(map, "contractNameTemplate", contractNameTemplate);
        put(map, "typeContractNameTemplate", typeContractNameTemplate);
        map.put("kotlinSuspend", Boolean.toString(kotlinSuspend));
        put(map, "subscriptionReturnType", subscriptionReturnType);
        put(map, "resolverReturnType", resolverReturnType);
        putList(map, "asyncResolverFields", asyncResolverFields);
        put(map, "environmentParameter", environmentParameter == null ? null : environmentParameter.toString());
        put(map, "throwsException", throwsException == null ? null : throwsException.toString());
        map.put("optionalForNullable", Boolean.toString(optionalForNullable));
        putList(map, "dataFetcherResultFields", dataFetcherResultFields);
        if (directiveAnnotations != null) {
            directiveAnnotations.forEach((key, value) -> map.put("directiveAnnotations." + key, value));
        }
        if (identifierMappings != null) {
            identifierMappings.forEach((key, value) -> map.put("identifierMappings." + key, value));
        }
        if (dataLoaderParameters != null) {
            dataLoaderParameters.forEach((key, value) -> map.put("dataLoaderParameters." + key, value));
        }
        putList(map, "contractAnnotations", contractAnnotations);
        putList(map, "modelAnnotations", modelAnnotations);
        putList(map, "modelInterfaces", modelInterfaces);
        put(map, "typeContracts", typeContracts);
        putList(map, "resolverFields", resolverFields);
        map.put("parameterizedFieldResolvers", Boolean.toString(parameterizedFieldResolvers));
        map.put("interfaceContracts", Boolean.toString(interfaceContracts));
        if (typeMappings != null) {
            typeMappings.forEach((key, value) -> map.put("typeMappings." + key, value));
        }
        map.put("typeMappingsFromDependencies", Boolean.toString(typeMappingsFromDependencies));
        map.put("generateBindingIndex", Boolean.toString(generateBindingIndex));
        if (warningsAsErrors) {
            map.put("warningsAsErrors", "true");
        }
        put(map, "beanConstructor", beanConstructor);
        put(map, "inputStyle", inputStyle);
        if (referenceDirectory != null) {
            map.put("referenceDirectory", referenceDirectory);
        }
        if (refresh) {
            map.put("refresh", "true");
        }
        if (scalarWireForms != null) {
            scalarWireForms.forEach((key, value) -> map.put("scalarWireForms." + key, value));
        }
        put(map, "unmappedScalars", unmappedScalars);
        put(map, "scalarCompatibility", scalarCompatibility);
        if (scalarCodecs != null) {
            scalarCodecs.forEach((key, value) -> map.put("scalarCodecs." + key, value));
        }
        put(map, "nameConstants", nameConstants);
        putList(map, "includes", includes);
        putList(map, "excludes", excludes);
        map.put("commentsAsDescriptions", Boolean.toString(commentsAsDescriptions));
        putList(map, "operationIncludes", operationIncludes);
        putList(map, "operationExcludes", operationExcludes);
        map.put("generateInterface", Boolean.toString(generateInterface));
        map.put("generateClientClass", Boolean.toString(generateClientClass));
        put(map, "clientClass", clientClass);
        put(map, "clientStyle", clientStyle);
        put(map, "clientPackageLayout", clientPackageLayout);
        put(map, "operationPackages", operationPackages);
        put(map, "typePackage", typePackage);
        put(map, "fragmentPackage", fragmentPackage);
        put(map, "clientInterface", clientInterface);
        put(map, "clientId", clientId);
        put(map, "clientSchema", clientSchema);
        put(map, "duplicateTypes", duplicateTypes);
        put(map, "modelFinality", modelFinality);
        put(map, "duplicateOperations", duplicateOperations);
        put(map, "deprecatedRequiredInputs", deprecatedRequiredInputs);
        if (schemaMaxTokens != null) {
            map.put("schemaMaxTokens", schemaMaxTokens.toString());
        }
        return map;
    }

    private String generatorVersion() {
        return plugin != null && plugin.getVersion() != null ? plugin.getVersion() : "unknown";
    }

    private void report(List<Diagnostic> diagnostics) {
        for (Diagnostic diagnostic : diagnostics) {
            String origin = diagnostic.origin() != null ? diagnostic.origin().path() + ":" + diagnostic.origin().line() + " " : "";
            String message = "[" + diagnostic.code() + "] " + origin + diagnostic.message();
            if (diagnostic.isError()) {
                getLog().error(message);
            } else {
                getLog().warn(message);
            }
        }
    }

    private static void put(Map<String, String> map, String key, String value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    /**
     * The options that name a class use the empty string for none, but Maven reads an empty element as an absent value, which has the
     * default. So {@code none} stands for the empty string; it is not a class name that the generator could use.
     */
    private static void putClassName(Map<String, String> map, String key, String value) {
        if (value != null) {
            map.put(key, NONE.equals(value.trim()) ? "" : value);
        }
    }

    private static void putList(Map<String, String> map, String key, List<String> values) {
        if (values != null) {
            map.put(key + ".size", Integer.toString(values.size()));
            for (int i = 0; i < values.size(); i++) {
                map.put(key + "." + i, values.get(i));
            }
        }
    }
}
