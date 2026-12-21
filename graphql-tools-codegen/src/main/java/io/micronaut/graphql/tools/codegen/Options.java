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
package io.micronaut.graphql.tools.codegen;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The options of the generator, and the single source of truth for them: the Gradle extension, the Maven mojo parameters and the
 * builder of the library map onto the components of this record by name. Schema files and the output directory are not options;
 * they are arguments of {@link GraphQLCodeGenerator#builder()}.
 *
 * <p>Every component has a string form, so the options cross Gradle worker isolation and Maven XML binding without a custom type:
 * {@link #toMap()} and {@link #fromMap(Map)}. A {@code String} is itself, a {@code boolean} is {@code true} or {@code false}, an
 * enum is its constant name, a list is {@code name.size} followed by {@code name.0}, {@code name.1} and so on, and a map is
 * {@code name.<key>}. {@code toMap()} lists only the values that differ from the default, in key order, so the form is canonical,
 * and {@code fromMap(toMap(options))} gives back an equal record.</p>
 *
 * <p>The names are in GraphQL vocabulary and do not reuse the names of the options of the compile-time processor. A record
 * accepts any value; {@link #validate()} reports the invalid ones and combinations as diagnostics.</p>
 *
 * @param language               the language of the generated sources. Default {@code JAVA}.
 * @param mode                   what is generated: a server or a client. Default {@code SERVER}. Client mode generates Java only.
 * @param compatibility          a preset that changes the defaults of other options; an option that is set explicitly wins.
 *                               {@code THIRD_PARTY_CODEGEN} changes {@code modelStyle}, {@code resolverReturnType},
 *                               {@code environmentParameter} and {@code throwsException} to {@code BEAN}, {@code COMPLETION_STAGE},
 *                               {@code true} and {@code true}, and needs mode {@code SERVER}. {@code GENERATED_TYPES_CLIENT} changes
 *                               {@code clientStyle}, {@code clientPackageLayout}, {@code operationPackages}, {@code unmappedScalars}
 *                               and {@code deprecatedRequiredInputs} to {@code APOLLO_LEGACY}, {@code SPLIT}, {@code SOURCE},
 *                               {@code OBJECT} and {@code ALLOW}, and needs mode {@code CLIENT}. Default {@code NONE}.
 * @param packageName            the Java package of the generated sources. Required: the default is the empty string, and
 *                               {@link #validate()} reports it.
 * @param modelPackage           the package of the model, input and enum types. Default is the empty string, which means
 *                               {@code <packageName>.model}.
 * @param resolverPackage        the package of the resolver contracts. Default is the empty string, which means
 *                               {@code <packageName>.resolver}.
 * @param namesPackage           the package of the name constants. Default is the empty string, which means
 *                               {@code <packageName>.names}.
 * @param generatedAnnotation    the class name of the annotation that marks generated types, or the empty string for none. Default
 *                               {@code javax.annotation.processing.Generated}, written without a date.
 * @param modelStyle             the shape of a model type. Default {@code RECORD}.
 * @param interfaceTypes         the selectors of the object types that are generated as non-sealed interfaces, so that a hand-written
 *                               class can implement them. An entry is the SDL name of an object type ({@code Entity}) or a directive
 *                               name with a leading {@code @} ({@code @open}), which selects every object type that applies it.
 *                               Default empty.
 * @param sealedAbstractTypes    whether a union and an interface are generated as {@code sealed} interfaces that permit their
 *                               members. Default {@code AUTO}: sealed when every member is a generated model type, and a plain
 *                               interface, with a diagnostic that says why, otherwise. {@code NEVER} generates plain interfaces.
 * @param inputOmission          how an input type shows that a nullable field was left out: {@code NONE} (the default) writes a
 *                               nullable component, {@code ARGUMENT_VALUE} writes an {@code ArgumentValue} component for each
 *                               nullable field that {@code omissionFields} selects.
 * @param omissionFields         the selectors of the input fields that {@code inputOmission} {@code ARGUMENT_VALUE} applies to:
 *                               {@code Type.field}, where either part may be {@code *}. Default empty, which selects every nullable
 *                               field of every input type. A non-null field is never an {@code ArgumentValue}. Setting it needs
 *                               {@code inputOmission} {@code ARGUMENT_VALUE}.
 * @param typeNamePrefix         a prefix for the name of every generated type. Default is the empty string.
 * @param typeNameSuffix         a suffix for the name of every generated type. Default is the empty string.
 * @param nullableAnnotation     the class name of the annotation on a nullable type, or the empty string for none. Default
 *                               {@code org.jspecify.annotations.Nullable}, in server and in client mode, and
 *                               {@code io.micronaut.core.annotation.Nullable} for language {@code GROOVY}. The JSpecify annotation
 *                               also makes the generator write a {@code @NullMarked} {@code package-info} for each package of Java models, except a package that holds
 *                               a class built through a no-arg constructor (bean models and inputs); Groovy output defaults to
 *                               {@link #DEFAULT_GROOVY_NULLABLE_ANNOTATION} and gets no {@code @NullMarked}.
 * @param rootContracts          how the resolver contracts of the root types are grouped: {@code PER_FIELD} is one contract for
 *                               each root field, {@code PER_TYPE} one for each root type and {@code NONE} none. Default
 *                               {@code PER_FIELD}.
 * @param contractNameTemplate   the name of a resolver contract, with the placeholders {@code {Field}} (the field name with a
 *                               capital first letter) and {@code {Operation}} (the root type name). Default
 *                               {@code {Field}{Operation}Resolver}. A {@code PER_TYPE} contract is named by the root type name and
 *                               {@code Contract}.
 * @param typeContractNameTemplate the name of a type resolver contract, with the placeholders {@code {Type}} (the SDL name of the type)
 *                               and, for {@code typeContracts} {@code PER_FIELD}, {@code {Field}} (the field name with a capital first
 *                               letter). Empty (the default) means {@code {Type}Resolver}, or {@code {Type}{Field}Resolver} for
 *                               {@code PER_FIELD}.
 * @param typeContracts          how the resolver contracts of the object types are grouped: {@code PER_TYPE} (the default) is one
 *                               contract for each object type that has resolver fields, {@code PER_FIELD} one for each such field
 *                               and {@code NONE} none. A contract is named {@code {Type}Resolver}, or {@code {Type}{Field}Resolver}
 *                               for {@code PER_FIELD}, with the SDL name of the type.
 * @param resolverFields         the selectors of the fields that a type contract resolves although they have no arguments: an entry is
 *                               an SDL type name ({@code Book}, every field of the type), {@code Type.field} or a directive name with a
 *                               leading {@code @}, which selects every field that applies it. Default empty.
 * @param parameterizedFieldResolvers whether a field with arguments is a method of a type contract. Default {@code true}; with
 *                               {@code false} the field is left out of the model and the contract, and the application declares its
 *                               resolver by hand.
 * @param interfaceContracts     whether the resolver fields of an interface type are one contract of the interface, and the
 *                               implementing object types leave them to it. Default {@code false}.
 * @param kotlinSuspend          whether a Kotlin contract method is {@code suspend}. Default {@code false}; it needs the language
 *                               {@code KOTLIN}.
 * @param subscriptionReturnType the class name of the type that a subscription method returns. Default
 *                               {@code org.reactivestreams.Publisher}; {@code kotlinx.coroutines.flow.Flow} needs the
 *                               language {@code KOTLIN}.
 * @param resolverReturnType     what a query, mutation or type contract method returns: {@code PLAIN} (the default, the value itself),
 *                               {@code COMPLETION_STAGE} ({@code java.util.concurrent.CompletionStage<T>}) or the qualified name of a
 *                               generic class with one type argument, a {@code CompletionStage} subtype or a single-value publisher such
 *                               as {@code reactor.core.publisher.Mono}. A subscription method returns {@code subscriptionReturnType}.
 * @param asyncResolverFields    the selectors of the fields whose method returns a {@code CompletionStage} while {@code resolverReturnType}
 *                               is {@code PLAIN}: an SDL type name, {@code Type.field} or a directive name with a leading {@code @}.
 *                               Default empty; it needs {@code resolverReturnType} {@code PLAIN}.
 * @param environmentParameter   whether every contract method takes the {@code graphql.schema.DataFetchingEnvironment} as its last
 *                               parameter. Default {@code false}.
 * @param throwsException        whether every contract method declares {@code throws Exception}. Default {@code false}.
 * @param optionalForNullable    whether a method that returns a nullable type returns {@code java.util.Optional} of it. Default
 *                               {@code false}.
 * @param dataFetcherResultFields the fields whose method returns {@code graphql.execution.DataFetcherResult}, or, for a property of a
 *                               generated object type, whose property holds one: {@code Type.field} wraps the
 *                               value, {@code Type.field[]} wraps each element of a list field. Default empty.
 * @param directiveAnnotations    the annotation that a directive adds, keyed by the directive name without {@code @}: the text of an
 *                               annotation ({@link AnnotationTemplate}) in which {@code {{argument}}} is the value of an argument of the
 *                               directive. The annotation goes on the contract method of a field, on the generated type that a type
 *                               definition declares, and on the record component or accessor of a field. For the built-in
 *                               {@code deprecated} directive, it also annotates enum values and field arguments emitted as resolver
 *                               parameters. Default empty.
 * @param contractAnnotations    the annotations (texts as in {@code directiveAnnotations}, without placeholders) that every generated resolver
 *                               contract gets. Default empty.
 * @param modelAnnotations       the annotations (texts as in {@code directiveAnnotations}, without placeholders) that every generated enum,
 *                               interface, union, record and input type gets. Default empty.
 * @param modelInterfaces        the fully qualified names of interfaces that every generated record, bean, Kotlin class and input type
 *                               implements in addition to the interfaces that the schema implies. A name that resolves on the class
 *                               path that the caller gives the generator, or in the JDK, must be an interface; a name that does not
 *                               resolve, such as a marker interface of the same module, is written as it is and left to the compiler.
 *                               Needs mode SERVER. Default empty.
 * @param typeMappings           the classes of custom scalars and of single fields, keyed by the SDL name ({@code Date}) or by
 *                               {@code Type.field}. A type-level key names a scalar, or an object, enum or input type that is an
 *                               existing class and generates nothing; {@code Type.field} maps a field whose type is a scalar, and is an
 *                               error for a field of another kind. Default empty, plus the presets of {@code ScalarPresets}; an
 *                               unmapped custom scalar is a diagnostic, never a silent {@code String}.
 * @param typeMappingsFromDependencies whether the generator reads {@code META-INF/micronaut-graphql-tools/type-mappings.properties} from
 *                               the dependency jars that the caller gives it, and applies the mappings below {@code typeMappings}.
 *                               Default {@code true}; it has no effect without dependencies. The generator always writes the file
 *                               for its own output.
 * @param scalarWireForms        the wire form of a custom scalar in mode {@code CLIENT}, keyed by the SDL name of the scalar, with the name
 *                               of a {@link ScalarWireForm} as the value. Default empty, plus the presets of
 *                               {@link ScalarWireForm#presetOf(String)}, which an entry replaces. The class that
 *                               {@code typeMappings} gives the scalar must support the form, or the scalar is a
 *                               {@code client-scalar-conflict} diagnostic. Setting it needs the mode {@code CLIENT}.
 * @param unmappedScalars        what mode {@code CLIENT} does with a custom scalar that no mapping gives a class: {@code ERROR} (the
 *                               {@code unmapped-scalar} error) or {@code OBJECT} (the class {@code Object}, whose value is whatever Micronaut
 *                               Serialization reads for the JSON token, and the warning {@code unmapped-scalar-object}). Default
 *                               {@code ERROR}. Setting {@code OBJECT} needs the mode {@code CLIENT}.
 * @param scalarCodecs           the codec class of a custom scalar in mode {@code CLIENT}, keyed by the SDL name of the scalar, with the
 *                               qualified name of a public, non-final {@code ScalarCodec} subclass that has a public constructor without parameters
 *                               as the value. The generated codec bean of the scalar extends the class instead of using a wire form, and wins over {@code scalarWireForms}. Default
 *                               empty. The class that {@code typeMappings} gives the scalar is still needed. Setting it needs the mode {@code CLIENT}.
 * @param identifierMappings     the identifier that a field, an input field, a field argument or an enum value gets in mode {@code SERVER}, keyed by
 *                               {@code Type.name} (the SDL name of the type and of the member) or {@code Type.field.argument} for an argument, with the identifier as the value. It is how a
 *                               member named like a keyword of the output language is generated: the member keeps its SDL name on the wire
 *                               through {@code @GraphQLField}. A keyword name without an entry fails with {@code reserved-name}. Default
 *                               empty. Setting it needs the mode {@code SERVER}.
 * @param nameConstants          which name constants are generated. Default {@code FIELDS}.
 * @param includes               the globs that select the schema files, relative to the schema root. Default
 *                               {@code **}{@code /*.graphqls} and {@code **}{@code /*.graphql}.
 * @param excludes               the globs that remove schema files from the selection. Default empty.
 * @param commentsAsDescriptions whether {@code #} comments before a definition are its description. Default {@code false}. The runtime
 *                               serves such comments as descriptions unless {@code micronaut.graphql.tools.schema.comment-descriptions}
 *                               is {@code none}, so {@code true} makes the generated docs carry the text that the default {@code raw} serves.
 * @param operationIncludes      the globs that select the operation documents of client mode, relative to the directory that holds
 *                               them. Default {@code **}{@code /*.graphql}. It applies to a directory only; documents that the caller
 *                               gives as files or as text are used as given.
 * @param operationExcludes      the globs that remove operation documents from the selection. Default empty.
 * @param generateInterface      whether client mode also generates a {@code @GraphQLClient} interface with one method for each query and
 *                               mutation, in {@code packageName}. A subscription is left out with the warning {@code subscription-not-in-interface}.
 *                               Default {@code false}; it needs mode {@code CLIENT}.
 * @param generateClientClass    whether client mode also generates a plain class with the same typed methods as the interface, which takes a
 *                               {@code GraphQLHttpClient} in its constructor and delegates each method to the generated request class, so that
 *                               the client is chosen at run time. It has a blocking method and, with the suffix {@code Async}, a
 *                               {@code CompletableFuture} method for each query and mutation, in {@code packageName}, and needs no
 *                               interface. A subscription is left out with the warning {@code subscription-not-in-interface}. Default
 *                               {@code false}; it needs mode {@code CLIENT}.
 * @param clientClass            the simple name of the generated client class. Default is the empty string, which means the name of
 *                               {@code clientInterface} and {@code Operations}, {@code ClientOperations} unless the interface is named.
 *                               It needs {@code generateClientClass}.
 * @param clientStyle            the shapes of the generated client: {@code DEFAULT} (the default) writes the record style, and
 *                               {@code APOLLO_LEGACY} writes the request class names, the nested layout and the data envelope of
 *                               the older generated-types client libraries. It needs mode {@code CLIENT}.
 * @param clientPackageLayout    where the generated types of a {@code APOLLO_LEGACY} client are written: {@code FLAT} (the default) is
 *                               one package, {@code SPLIT} puts the inputs, the enums and the scalar codecs in {@code typePackage}
 *                               and the fragments in {@code fragmentPackage}. It needs the client style {@code APOLLO_LEGACY}.
 * @param operationPackages      the package of the request classes of a {@code APOLLO_LEGACY} client: {@code MODEL} (the default) is
 *                               {@code modelPackage}, {@code SOURCE} adds the dotted directory of the operation document, relative
 *                               to its operation directory. It needs the client style {@code APOLLO_LEGACY}.
 * @param typePackage            the package of the inputs, enums and scalar codecs of a {@code SPLIT} client. Default is the empty
 *                               string, which means {@code <modelPackage>.type}. It needs {@code clientPackageLayout} {@code SPLIT}.
 * @param fragmentPackage        the package of the fragments of a {@code SPLIT} client. Default is the empty string, which means
 *                               {@code <modelPackage>.fragment}. It needs {@code clientPackageLayout} {@code SPLIT}.
 * @param clientInterface        the simple name of the generated interface. Default {@code Client}.
 * @param clientId               the {@code id} of the {@code @GraphQLClient} annotation of the generated interface: the service id or
 *                               the URL of the server. Default is the empty string, which leaves the member out.
 * @param clientSchema           the {@code schema} of the {@code @GraphQLClient} annotation, the name of the client schema that the
 *                               operations are checked against. Default is the empty string, the schema without a name.
 * @param duplicateTypes         what to do with a type defined in more than one schema file: {@code ERROR} (the default) reports
 *                               it, {@code MERGE} merges identical definitions and still reports one that differs.
 * @param duplicateOperations    what to do with an operation defined in more than one operation document: {@code ERROR} (the
 *                               default) reports it, {@code DEDUPLICATE} drops identical definitions of one operation or fragment
 *                               and still reports one that differs. It needs mode {@code CLIENT}.
 * @param deprecatedRequiredInputs whether a deprecated required input field or argument is an error: {@code ERROR} (the default),
 *                               or {@code ALLOW}, which passes it with a warning. It needs mode {@code CLIENT}.
 * @param generateBindingIndex     whether server codegen emits a schema-bound runtime binding index; default {@code false}
 * @param schemaMaxTokens        the most tokens that one schema file may have, or {@code null} (the default) for the default limit of the
 *                               SDL parser of graphql-java. A file over the limit is a {@code schema-syntax-error} that names this option.
 *                               A value that is not positive is an {@code invalid-option-value} error.
 * @param warningsAsErrors       default {@code false}; when {@code true}, every warning is promoted to an error, so the generation fails
 *                               with it and writes no file
 * @param modelFinality          whether a bean model class can be extended: {@code FINAL} (the default) or {@code OPEN}. {@code OPEN} needs
 *                               mode {@code SERVER}, language {@code JAVA} or {@code KOTLIN} and {@code modelStyle} {@code BEAN}.
 * @param beanConstructor        whether a bean object model also gets a public all-args constructor, with the properties in schema field order
 *                              and the exact field types, besides an explicit no-arg constructor: {@code NONE} (the default) or
 *                              {@code ALL_ARGS}. It applies to object models of {@code modelStyle} {@code BEAN} in Java and Kotlin, and
 *                              {@code ALL_ARGS} with {@code modelStyle} {@code RECORD} is an error. Groovy already writes the constructor, so
 *                              it changes nothing there. Needs mode SERVER.
 * @param inputStyle             the shape of an input type: {@code RECORD} (the default) is a record in Java and an immutable data class in
 *                              Kotlin, {@code BEAN} is a final class with getters and setters, a no-arg constructor and an all-args
 *                              constructor annotated {@code @Creator} in Java, and a data class with {@code var} properties in Kotlin.
 *                              Groovy inputs are mutable in both styles. It does not depend on {@code modelStyle}. Needs mode SERVER.
 * @param openInterfaceTypes    the SDL interface types that are generated as plain interfaces, not sealed. Every other interface
 *                               and union keeps the {@code sealedAbstractTypes} behaviour. An entry that names no interface type is a
 *                               warning with the code {@code unused-interface-type}. Default empty.
 * @param referenceDirectory  the directory of the reviewed generated sources, or unset (the default, off): the build checks the generated
 *                               files against it, file by file; with {@code refresh} it writes them instead. The plugins resolve a relative path
 *                               against the project directory, and the directory must be inside it.
 * @param refresh             whether a refresh rewrites the reference directory instead of checking it; default {@code false}. Needs referenceDirectory.
 * @param dataLoaderParameters  the {@code DataLoader} parameter of a resolver contract method in mode {@code SERVER}, keyed by {@code Type.field}
 *                               (the SDL names) with {@code loaderName<Key, Value>} as the value. The method gets the parameter
 *                               {@code DataLoader<Key, Value> loaderName} after the arguments of the field and before the
 *                               {@code DataFetchingEnvironment}. A key or a value is a qualified class name, the name of a generated schema
 *                               type, or a {@code java.lang} class such as {@code Long}. Default empty. Setting it needs the mode {@code SERVER}
 *                               and no {@code generateBindingIndex}.
 * @param scalarCompatibility  the wire profile of the date and time scalars in mode {@code CLIENT}: {@code GRAPHQL_JAVA_DATETIME} gives a
 *                               {@code LocalDateTime} and a {@code java.util.Date} the wire of graphql-java-datetime, which a server with
 *                               {@code micronaut.graphql.tools.scalars.compatibility=graphql-java-datetime} reads and writes, and the other
 *                               date and time classes that profile's strings. An entry of {@code scalarWireForms} or {@code scalarCodecs}
 *                               wins for its scalar. Default {@code NONE}. Setting it needs the mode {@code CLIENT}.
 * @param interfaceAccessors     the accessor names of an object type that {@code interfaceTypes} generates as an interface, whatever
 *                               {@code modelStyle} is: {@code FOLLOW_MODEL_STYLE} (the default) follows it, {@code FLUENT} writes
 *                               {@code id()} and, in Java, {@code @AccessorsStyle(readPrefixes = "")}, so a hand-written record
 *                               can implement the interface, and {@code BEAN} writes {@code getId()}. An SDL interface and a union
 *                               keep following {@code modelStyle}, and Kotlin interfaces declare properties in every case. A
 *                               selected type that implements an SDL interface with fields needs the style of that interface. Needs the mode {@code SERVER}.
 */
public record Options(
        Language language,
        Mode mode,
        Compatibility compatibility,
        String packageName,
        String modelPackage,
        String resolverPackage,
        String namesPackage,
        String generatedAnnotation,
        ModelStyle modelStyle,
        List<String> interfaceTypes,
        SealedAbstractTypes sealedAbstractTypes,
        InputOmission inputOmission,
        List<String> omissionFields,
        String typeNamePrefix,
        String typeNameSuffix,
        String nullableAnnotation,
        RootContracts rootContracts,
        String contractNameTemplate,
        String typeContractNameTemplate,
        boolean kotlinSuspend,
        String subscriptionReturnType,
        String resolverReturnType,
        List<String> asyncResolverFields,
        boolean environmentParameter,
        boolean throwsException,
        boolean optionalForNullable,
        List<String> dataFetcherResultFields,
        Map<String, String> directiveAnnotations,
        List<String> contractAnnotations,
        List<String> modelAnnotations,
        List<String> modelInterfaces,
        TypeContracts typeContracts,
        List<String> resolverFields,
        boolean parameterizedFieldResolvers,
        boolean interfaceContracts,
        Map<String, String> typeMappings,
        boolean typeMappingsFromDependencies,
        Map<String, String> scalarWireForms,
        UnmappedScalars unmappedScalars,
        Map<String, String> scalarCodecs,
        Map<String, String> identifierMappings,
        NameConstants nameConstants,
        List<String> includes,
        List<String> excludes,
        boolean commentsAsDescriptions,
        List<String> operationIncludes,
        List<String> operationExcludes,
        boolean generateInterface,
        ClientStyle clientStyle,
        ClientPackageLayout clientPackageLayout,
        OperationPackages operationPackages,
        String typePackage,
        String fragmentPackage,
        String clientInterface,
        String clientId,
        String clientSchema,
        DuplicateTypes duplicateTypes,
        DuplicateOperations duplicateOperations,
        DeprecatedRequiredInputs deprecatedRequiredInputs,
        boolean generateBindingIndex,
        Integer schemaMaxTokens,
        boolean warningsAsErrors,
        ModelFinality modelFinality,
        BeanConstructor beanConstructor,
        InputStyle inputStyle,
        List<String> openInterfaceTypes,
        String referenceDirectory,
        boolean refresh,
        Map<String, String> dataLoaderParameters,
        ScalarCompatibility scalarCompatibility,
        boolean generateClientClass,
        String clientClass,
        InterfaceAccessors interfaceAccessors) {

    /** The default of {@code generatedAnnotation}. */
    public static final String DEFAULT_GENERATED_ANNOTATION = "javax.annotation.processing.Generated";

    /** The default of {@code nullableAnnotation} in client mode. */
    public static final String DEFAULT_CLIENT_NULLABLE_ANNOTATION = "org.jspecify.annotations.Nullable";

    /** The default of {@code nullableAnnotation} in server mode, the same as in client mode. */
    public static final String DEFAULT_SERVER_NULLABLE_ANNOTATION = DEFAULT_CLIENT_NULLABLE_ANNOTATION;

    /**
     * The default of {@code nullableAnnotation} for {@code language} {@code GROOVY}, a declaration annotation: the stub that Groovy's joint
     * compilation writes puts a type annotation before a qualified type name, which {@code javac} rejects.
     */
    public static final String DEFAULT_GROOVY_NULLABLE_ANNOTATION = "io.micronaut.core.annotation.Nullable";

    /** The default of {@code contractNameTemplate}. */
    public static final String DEFAULT_CONTRACT_NAME_TEMPLATE = "{Field}{Operation}Resolver";

    /** The default of {@code subscriptionReturnType}. */
    public static final String DEFAULT_SUBSCRIPTION_RETURN_TYPE = "org.reactivestreams.Publisher";

    /** The value of {@code resolverReturnType} that returns the value itself, and its default. */
    public static final String RESOLVER_RETURN_PLAIN = "PLAIN";

    /** The value of {@code resolverReturnType} that returns a {@code java.util.concurrent.CompletionStage}. */
    public static final String RESOLVER_RETURN_COMPLETION_STAGE = "COMPLETION_STAGE";

    /** The default of {@code includes}. */
    public static final List<String> DEFAULT_INCLUDES = List.of("**/*.graphqls", "**/*.graphql");

    /** The default of {@code clientInterface}. */
    public static final String DEFAULT_CLIENT_INTERFACE = "Client";

    /** The suffix of the default of {@code clientClass}, after the name of {@code clientInterface}. */
    public static final String DEFAULT_CLIENT_CLASS_SUFFIX = "Operations";

    /** The suffix of the name of the future method of the generated client class, after the name of the blocking method. */
    public static final String CLIENT_CLASS_ASYNC_SUFFIX = "Async";

    /** The default of {@code operationIncludes}. */
    public static final List<String> DEFAULT_OPERATION_INCLUDES = List.of("**/*.graphql");

    /** The {@code subscriptionReturnType} of a Kotlin subscription that returns a coroutine flow. */
    static final String KOTLIN_FLOW = "kotlinx.coroutines.flow.Flow";

    /**
     * Creates options with the original component set, leaving compiled binding generation off.
     *
     * @param language language of generated sources
     * @param mode server or client generation
     * @param compatibility compatibility preset
     * @param packageName root package
     * @param modelPackage model package
     * @param resolverPackage resolver package
     * @param namesPackage names package
     * @param generatedAnnotation generated annotation name
     * @param modelStyle model output shape
     * @param interfaceTypes interface types to generate
     * @param sealedAbstractTypes sealed abstract type policy
     * @param inputOmission input omission policy
     * @param omissionFields input omission fields
     * @param typeNamePrefix generated type prefix
     * @param typeNameSuffix generated type suffix
     * @param nullableAnnotation nullable annotation name
     * @param rootContracts root contract grouping
     * @param contractNameTemplate root contract name template
     * @param typeContractNameTemplate type contract name template
     * @param kotlinSuspend whether Kotlin resolvers use suspend methods
     * @param subscriptionReturnType subscription result type
     * @param resolverReturnType resolver result type
     * @param asyncResolverFields asynchronous resolver fields
     * @param environmentParameter whether contracts include the GraphQL environment
     * @param throwsException whether contract methods declare Exception
     * @param optionalForNullable whether nullable returns use Optional
     * @param dataFetcherResultFields fields returning DataFetcherResult
     * @param directiveAnnotations directive annotation mappings
     * @param contractAnnotations annotations on generated contracts
     * @param modelAnnotations annotations on generated models
     * @param typeContracts type contract grouping
     * @param resolverFields type resolver fields
     * @param parameterizedFieldResolvers whether field resolvers are parameterized
     * @param interfaceContracts whether interface contracts are generated
     * @param typeMappings type name to class mappings
     * @param typeMappingsFromDependencies whether dependency mappings are read
     * @param scalarWireForms scalar wire forms
     * @param unmappedScalars client handling of unmapped scalars
     * @param scalarCodecs scalar codec classes
     * @param identifierMappings identifiers of members that are keywords of the output language
     * @param nameConstants generated name constants
     * @param includes schema file globs
     * @param excludes excluded schema file globs
     * @param commentsAsDescriptions whether comments become descriptions
     * @param operationIncludes operation file globs
     * @param operationExcludes excluded operation file globs
     * @param generateInterface whether the client interface is generated
     * @param clientStyle client style
     * @param clientPackageLayout client package layout
     * @param operationPackages operation package layout
     * @param typePackage client type package
     * @param fragmentPackage client fragment package
     * @param clientInterface client interface name
     * @param clientId client id
     * @param clientSchema client schema name
     * @param duplicateTypes duplicate schema type policy
     * @param duplicateOperations duplicate operation policy
     * @param deprecatedRequiredInputs deprecated required input policy
     */
    public Options(Language language, Mode mode, Compatibility compatibility, String packageName, String modelPackage,
                   String resolverPackage, String namesPackage, String generatedAnnotation, ModelStyle modelStyle,
                   List<String> interfaceTypes, SealedAbstractTypes sealedAbstractTypes, InputOmission inputOmission,
                   List<String> omissionFields, String typeNamePrefix, String typeNameSuffix, String nullableAnnotation,
                   RootContracts rootContracts, String contractNameTemplate, String typeContractNameTemplate,
                   boolean kotlinSuspend, String subscriptionReturnType, String resolverReturnType,
                   List<String> asyncResolverFields, boolean environmentParameter, boolean throwsException,
                   boolean optionalForNullable, List<String> dataFetcherResultFields, Map<String, String> directiveAnnotations,
                   List<String> contractAnnotations, List<String> modelAnnotations, TypeContracts typeContracts,
                   List<String> resolverFields, boolean parameterizedFieldResolvers, boolean interfaceContracts,
                   Map<String, String> typeMappings, boolean typeMappingsFromDependencies, Map<String, String> scalarWireForms,
                   UnmappedScalars unmappedScalars, Map<String, String> scalarCodecs, Map<String, String> identifierMappings,
                   NameConstants nameConstants,
                   List<String> includes, List<String> excludes, boolean commentsAsDescriptions,
                   List<String> operationIncludes, List<String> operationExcludes, boolean generateInterface,
                   ClientStyle clientStyle, ClientPackageLayout clientPackageLayout, OperationPackages operationPackages,
                   String typePackage, String fragmentPackage, String clientInterface, String clientId, String clientSchema,
                   DuplicateTypes duplicateTypes, DuplicateOperations duplicateOperations,
                   DeprecatedRequiredInputs deprecatedRequiredInputs) {
        this(language, mode, compatibility, packageName, modelPackage, resolverPackage, namesPackage, generatedAnnotation,
                modelStyle, interfaceTypes, sealedAbstractTypes, inputOmission, omissionFields, typeNamePrefix, typeNameSuffix,
                nullableAnnotation, rootContracts, contractNameTemplate, typeContractNameTemplate, kotlinSuspend,
                subscriptionReturnType, resolverReturnType, asyncResolverFields, environmentParameter, throwsException,
                optionalForNullable, dataFetcherResultFields, directiveAnnotations, contractAnnotations, modelAnnotations,
                List.of(), typeContracts, resolverFields, parameterizedFieldResolvers, interfaceContracts, typeMappings,
                typeMappingsFromDependencies, scalarWireForms, unmappedScalars, scalarCodecs, identifierMappings, nameConstants, includes, excludes,
                commentsAsDescriptions, operationIncludes, operationExcludes, generateInterface, clientStyle, clientPackageLayout,
                operationPackages, typePackage, fragmentPackage, clientInterface, clientId, clientSchema, duplicateTypes,
                duplicateOperations, deprecatedRequiredInputs, false, null, false, ModelFinality.FINAL, BeanConstructor.NONE, InputStyle.RECORD, List.of(), null, false, Map.of(), ScalarCompatibility.NONE, false, "", InterfaceAccessors.FOLLOW_MODEL_STYLE);
    }

    /**
     * Creates the options without {@code openInterfaceTypes}, which takes its default.
     *
     * @deprecated the canonical constructor before {@code openInterfaceTypes} was added; use
     *             {@link #builder()} or the canonical constructor
     */
    @Deprecated
    public Options(
            Language language,
            Mode mode,
            Compatibility compatibility,
            String packageName,
            String modelPackage,
            String resolverPackage,
            String namesPackage,
            String generatedAnnotation,
            ModelStyle modelStyle,
            List<String> interfaceTypes,
            SealedAbstractTypes sealedAbstractTypes,
            InputOmission inputOmission,
            List<String> omissionFields,
            String typeNamePrefix,
            String typeNameSuffix,
            String nullableAnnotation,
            RootContracts rootContracts,
            String contractNameTemplate,
            String typeContractNameTemplate,
            boolean kotlinSuspend,
            String subscriptionReturnType,
            String resolverReturnType,
            List<String> asyncResolverFields,
            boolean environmentParameter,
            boolean throwsException,
            boolean optionalForNullable,
            List<String> dataFetcherResultFields,
            Map<String, String> directiveAnnotations,
            List<String> contractAnnotations,
            List<String> modelAnnotations,
            List<String> modelInterfaces,
            TypeContracts typeContracts,
            List<String> resolverFields,
            boolean parameterizedFieldResolvers,
            boolean interfaceContracts,
            Map<String, String> typeMappings,
            boolean typeMappingsFromDependencies,
            Map<String, String> scalarWireForms,
            UnmappedScalars unmappedScalars,
            Map<String, String> scalarCodecs,
            Map<String, String> identifierMappings,
            NameConstants nameConstants,
            List<String> includes,
            List<String> excludes,
            boolean commentsAsDescriptions,
            List<String> operationIncludes,
            List<String> operationExcludes,
            boolean generateInterface,
            ClientStyle clientStyle,
            ClientPackageLayout clientPackageLayout,
            OperationPackages operationPackages,
            String typePackage,
            String fragmentPackage,
            String clientInterface,
            String clientId,
            String clientSchema,
            DuplicateTypes duplicateTypes,
            DuplicateOperations duplicateOperations,
            DeprecatedRequiredInputs deprecatedRequiredInputs,
            boolean generateBindingIndex,
            Integer schemaMaxTokens,
            boolean warningsAsErrors,
            ModelFinality modelFinality,
            BeanConstructor beanConstructor,
            InputStyle inputStyle) {
        this(language, mode, compatibility, packageName, modelPackage, resolverPackage, namesPackage, generatedAnnotation, modelStyle, interfaceTypes, sealedAbstractTypes, inputOmission, omissionFields, typeNamePrefix, typeNameSuffix, nullableAnnotation, rootContracts, contractNameTemplate, typeContractNameTemplate, kotlinSuspend, subscriptionReturnType, resolverReturnType, asyncResolverFields, environmentParameter, throwsException, optionalForNullable, dataFetcherResultFields, directiveAnnotations, contractAnnotations, modelAnnotations, modelInterfaces, typeContracts, resolverFields, parameterizedFieldResolvers, interfaceContracts, typeMappings, typeMappingsFromDependencies, scalarWireForms, unmappedScalars, scalarCodecs, identifierMappings, nameConstants, includes, excludes, commentsAsDescriptions, operationIncludes, operationExcludes, generateInterface, clientStyle, clientPackageLayout, operationPackages, typePackage, fragmentPackage, clientInterface, clientId, clientSchema, duplicateTypes, duplicateOperations, deprecatedRequiredInputs, generateBindingIndex, schemaMaxTokens, warningsAsErrors, modelFinality, beanConstructor, inputStyle, List.of(), null, false, Map.of(), ScalarCompatibility.NONE, false, "", InterfaceAccessors.FOLLOW_MODEL_STYLE);
    }

    /**
     * Creates the options without {@code referenceDirectory} and {@code refresh}, which take their defaults.
     *
     * @deprecated the canonical constructor before {@code referenceDirectory} and {@code refresh} were added; use
     *             {@link #builder()} or the canonical constructor
     */
    @Deprecated
    public Options(
            Language language,
            Mode mode,
            Compatibility compatibility,
            String packageName,
            String modelPackage,
            String resolverPackage,
            String namesPackage,
            String generatedAnnotation,
            ModelStyle modelStyle,
            List<String> interfaceTypes,
            SealedAbstractTypes sealedAbstractTypes,
            InputOmission inputOmission,
            List<String> omissionFields,
            String typeNamePrefix,
            String typeNameSuffix,
            String nullableAnnotation,
            RootContracts rootContracts,
            String contractNameTemplate,
            String typeContractNameTemplate,
            boolean kotlinSuspend,
            String subscriptionReturnType,
            String resolverReturnType,
            List<String> asyncResolverFields,
            boolean environmentParameter,
            boolean throwsException,
            boolean optionalForNullable,
            List<String> dataFetcherResultFields,
            Map<String, String> directiveAnnotations,
            List<String> contractAnnotations,
            List<String> modelAnnotations,
            List<String> modelInterfaces,
            TypeContracts typeContracts,
            List<String> resolverFields,
            boolean parameterizedFieldResolvers,
            boolean interfaceContracts,
            Map<String, String> typeMappings,
            boolean typeMappingsFromDependencies,
            Map<String, String> scalarWireForms,
            UnmappedScalars unmappedScalars,
            Map<String, String> scalarCodecs,
            Map<String, String> identifierMappings,
            NameConstants nameConstants,
            List<String> includes,
            List<String> excludes,
            boolean commentsAsDescriptions,
            List<String> operationIncludes,
            List<String> operationExcludes,
            boolean generateInterface,
            ClientStyle clientStyle,
            ClientPackageLayout clientPackageLayout,
            OperationPackages operationPackages,
            String typePackage,
            String fragmentPackage,
            String clientInterface,
            String clientId,
            String clientSchema,
            DuplicateTypes duplicateTypes,
            DuplicateOperations duplicateOperations,
            DeprecatedRequiredInputs deprecatedRequiredInputs,
            boolean generateBindingIndex,
            Integer schemaMaxTokens,
            boolean warningsAsErrors,
            ModelFinality modelFinality,
            BeanConstructor beanConstructor,
            InputStyle inputStyle,
            List<String> openInterfaceTypes) {
        this(language, mode, compatibility, packageName, modelPackage, resolverPackage, namesPackage, generatedAnnotation, modelStyle, interfaceTypes, sealedAbstractTypes, inputOmission, omissionFields, typeNamePrefix, typeNameSuffix, nullableAnnotation, rootContracts, contractNameTemplate, typeContractNameTemplate, kotlinSuspend, subscriptionReturnType, resolverReturnType, asyncResolverFields, environmentParameter, throwsException, optionalForNullable, dataFetcherResultFields, directiveAnnotations, contractAnnotations, modelAnnotations, modelInterfaces, typeContracts, resolverFields, parameterizedFieldResolvers, interfaceContracts, typeMappings, typeMappingsFromDependencies, scalarWireForms, unmappedScalars, scalarCodecs, identifierMappings, nameConstants, includes, excludes, commentsAsDescriptions, operationIncludes, operationExcludes, generateInterface, clientStyle, clientPackageLayout, operationPackages, typePackage, fragmentPackage, clientInterface, clientId, clientSchema, duplicateTypes, duplicateOperations, deprecatedRequiredInputs, generateBindingIndex, schemaMaxTokens, warningsAsErrors, modelFinality, beanConstructor, inputStyle, openInterfaceTypes, null, false, Map.of(), ScalarCompatibility.NONE, false, "", InterfaceAccessors.FOLLOW_MODEL_STYLE);
    }

    /**
     * Creates the options without {@code generateClientClass}, {@code clientClass} and {@code interfaceAccessors}, which are {@code false}, empty and
     * {@code FOLLOW_MODEL_STYLE}.
     *
     * @deprecated the canonical constructor before {@code generateClientClass} was added; use
     *             {@link #builder()} or the canonical constructor
     */
    @Deprecated
    public Options(
            Language language,
            Mode mode,
            Compatibility compatibility,
            String packageName,
            String modelPackage,
            String resolverPackage,
            String namesPackage,
            String generatedAnnotation,
            ModelStyle modelStyle,
            List<String> interfaceTypes,
            SealedAbstractTypes sealedAbstractTypes,
            InputOmission inputOmission,
            List<String> omissionFields,
            String typeNamePrefix,
            String typeNameSuffix,
            String nullableAnnotation,
            RootContracts rootContracts,
            String contractNameTemplate,
            String typeContractNameTemplate,
            boolean kotlinSuspend,
            String subscriptionReturnType,
            String resolverReturnType,
            List<String> asyncResolverFields,
            boolean environmentParameter,
            boolean throwsException,
            boolean optionalForNullable,
            List<String> dataFetcherResultFields,
            Map<String, String> directiveAnnotations,
            List<String> contractAnnotations,
            List<String> modelAnnotations,
            List<String> modelInterfaces,
            TypeContracts typeContracts,
            List<String> resolverFields,
            boolean parameterizedFieldResolvers,
            boolean interfaceContracts,
            Map<String, String> typeMappings,
            boolean typeMappingsFromDependencies,
            Map<String, String> scalarWireForms,
            UnmappedScalars unmappedScalars,
            Map<String, String> scalarCodecs,
            Map<String, String> identifierMappings,
            NameConstants nameConstants,
            List<String> includes,
            List<String> excludes,
            boolean commentsAsDescriptions,
            List<String> operationIncludes,
            List<String> operationExcludes,
            boolean generateInterface,
            ClientStyle clientStyle,
            ClientPackageLayout clientPackageLayout,
            OperationPackages operationPackages,
            String typePackage,
            String fragmentPackage,
            String clientInterface,
            String clientId,
            String clientSchema,
            DuplicateTypes duplicateTypes,
            DuplicateOperations duplicateOperations,
            DeprecatedRequiredInputs deprecatedRequiredInputs,
            boolean generateBindingIndex,
            Integer schemaMaxTokens,
            boolean warningsAsErrors,
            ModelFinality modelFinality,
            BeanConstructor beanConstructor,
            InputStyle inputStyle,
            List<String> openInterfaceTypes,
            String referenceDirectory,
            boolean refresh,
            Map<String, String> dataLoaderParameters,
            ScalarCompatibility scalarCompatibility) {
        this(language, mode, compatibility, packageName, modelPackage, resolverPackage, namesPackage, generatedAnnotation, modelStyle, interfaceTypes, sealedAbstractTypes, inputOmission, omissionFields, typeNamePrefix, typeNameSuffix, nullableAnnotation, rootContracts, contractNameTemplate, typeContractNameTemplate, kotlinSuspend, subscriptionReturnType, resolverReturnType, asyncResolverFields, environmentParameter, throwsException, optionalForNullable, dataFetcherResultFields, directiveAnnotations, contractAnnotations, modelAnnotations, modelInterfaces, typeContracts, resolverFields, parameterizedFieldResolvers, interfaceContracts, typeMappings, typeMappingsFromDependencies, scalarWireForms, unmappedScalars, scalarCodecs, identifierMappings, nameConstants, includes, excludes, commentsAsDescriptions, operationIncludes, operationExcludes, generateInterface, clientStyle, clientPackageLayout, operationPackages, typePackage, fragmentPackage, clientInterface, clientId, clientSchema, duplicateTypes, duplicateOperations, deprecatedRequiredInputs, generateBindingIndex, schemaMaxTokens, warningsAsErrors, modelFinality, beanConstructor, inputStyle, openInterfaceTypes, referenceDirectory, refresh, dataLoaderParameters, scalarCompatibility, false, "", InterfaceAccessors.FOLLOW_MODEL_STYLE);
    }

    /**
     * Creates the options without {@code interfaceAccessors}, which is {@code FOLLOW_MODEL_STYLE}.
     *
     * @deprecated the canonical constructor before {@code interfaceAccessors} was added; use
     *             {@link #builder()} or the canonical constructor
     */
    @Deprecated
    public Options(
            Language language,
            Mode mode,
            Compatibility compatibility,
            String packageName,
            String modelPackage,
            String resolverPackage,
            String namesPackage,
            String generatedAnnotation,
            ModelStyle modelStyle,
            List<String> interfaceTypes,
            SealedAbstractTypes sealedAbstractTypes,
            InputOmission inputOmission,
            List<String> omissionFields,
            String typeNamePrefix,
            String typeNameSuffix,
            String nullableAnnotation,
            RootContracts rootContracts,
            String contractNameTemplate,
            String typeContractNameTemplate,
            boolean kotlinSuspend,
            String subscriptionReturnType,
            String resolverReturnType,
            List<String> asyncResolverFields,
            boolean environmentParameter,
            boolean throwsException,
            boolean optionalForNullable,
            List<String> dataFetcherResultFields,
            Map<String, String> directiveAnnotations,
            List<String> contractAnnotations,
            List<String> modelAnnotations,
            List<String> modelInterfaces,
            TypeContracts typeContracts,
            List<String> resolverFields,
            boolean parameterizedFieldResolvers,
            boolean interfaceContracts,
            Map<String, String> typeMappings,
            boolean typeMappingsFromDependencies,
            Map<String, String> scalarWireForms,
            UnmappedScalars unmappedScalars,
            Map<String, String> scalarCodecs,
            Map<String, String> identifierMappings,
            NameConstants nameConstants,
            List<String> includes,
            List<String> excludes,
            boolean commentsAsDescriptions,
            List<String> operationIncludes,
            List<String> operationExcludes,
            boolean generateInterface,
            ClientStyle clientStyle,
            ClientPackageLayout clientPackageLayout,
            OperationPackages operationPackages,
            String typePackage,
            String fragmentPackage,
            String clientInterface,
            String clientId,
            String clientSchema,
            DuplicateTypes duplicateTypes,
            DuplicateOperations duplicateOperations,
            DeprecatedRequiredInputs deprecatedRequiredInputs,
            boolean generateBindingIndex,
            Integer schemaMaxTokens,
            boolean warningsAsErrors,
            ModelFinality modelFinality,
            BeanConstructor beanConstructor,
            InputStyle inputStyle,
            List<String> openInterfaceTypes,
            String referenceDirectory,
            boolean refresh,
            Map<String, String> dataLoaderParameters,
            ScalarCompatibility scalarCompatibility,
            boolean generateClientClass,
            String clientClass) {
        this(language, mode, compatibility, packageName, modelPackage, resolverPackage, namesPackage, generatedAnnotation, modelStyle, interfaceTypes, sealedAbstractTypes, inputOmission, omissionFields, typeNamePrefix, typeNameSuffix, nullableAnnotation, rootContracts, contractNameTemplate, typeContractNameTemplate, kotlinSuspend, subscriptionReturnType, resolverReturnType, asyncResolverFields, environmentParameter, throwsException, optionalForNullable, dataFetcherResultFields, directiveAnnotations, contractAnnotations, modelAnnotations, modelInterfaces, typeContracts, resolverFields, parameterizedFieldResolvers, interfaceContracts, typeMappings, typeMappingsFromDependencies, scalarWireForms, unmappedScalars, scalarCodecs, identifierMappings, nameConstants, includes, excludes, commentsAsDescriptions, operationIncludes, operationExcludes, generateInterface, clientStyle, clientPackageLayout, operationPackages, typePackage, fragmentPackage, clientInterface, clientId, clientSchema, duplicateTypes, duplicateOperations, deprecatedRequiredInputs, generateBindingIndex, schemaMaxTokens, warningsAsErrors, modelFinality, beanConstructor, inputStyle, openInterfaceTypes, referenceDirectory, refresh, dataLoaderParameters, scalarCompatibility, generateClientClass, clientClass, InterfaceAccessors.FOLLOW_MODEL_STYLE);
    }

    /**
     * Creates the options without {@code scalarCompatibility}, which is {@code NONE}.
     *
     * @deprecated the canonical constructor before {@code scalarCompatibility} was added; use
     *             {@link #builder()} or the canonical constructor
     */
    @Deprecated
    public Options(
            Language language,
            Mode mode,
            Compatibility compatibility,
            String packageName,
            String modelPackage,
            String resolverPackage,
            String namesPackage,
            String generatedAnnotation,
            ModelStyle modelStyle,
            List<String> interfaceTypes,
            SealedAbstractTypes sealedAbstractTypes,
            InputOmission inputOmission,
            List<String> omissionFields,
            String typeNamePrefix,
            String typeNameSuffix,
            String nullableAnnotation,
            RootContracts rootContracts,
            String contractNameTemplate,
            String typeContractNameTemplate,
            boolean kotlinSuspend,
            String subscriptionReturnType,
            String resolverReturnType,
            List<String> asyncResolverFields,
            boolean environmentParameter,
            boolean throwsException,
            boolean optionalForNullable,
            List<String> dataFetcherResultFields,
            Map<String, String> directiveAnnotations,
            List<String> contractAnnotations,
            List<String> modelAnnotations,
            List<String> modelInterfaces,
            TypeContracts typeContracts,
            List<String> resolverFields,
            boolean parameterizedFieldResolvers,
            boolean interfaceContracts,
            Map<String, String> typeMappings,
            boolean typeMappingsFromDependencies,
            Map<String, String> scalarWireForms,
            UnmappedScalars unmappedScalars,
            Map<String, String> scalarCodecs,
            Map<String, String> identifierMappings,
            NameConstants nameConstants,
            List<String> includes,
            List<String> excludes,
            boolean commentsAsDescriptions,
            List<String> operationIncludes,
            List<String> operationExcludes,
            boolean generateInterface,
            ClientStyle clientStyle,
            ClientPackageLayout clientPackageLayout,
            OperationPackages operationPackages,
            String typePackage,
            String fragmentPackage,
            String clientInterface,
            String clientId,
            String clientSchema,
            DuplicateTypes duplicateTypes,
            DuplicateOperations duplicateOperations,
            DeprecatedRequiredInputs deprecatedRequiredInputs,
            boolean generateBindingIndex,
            Integer schemaMaxTokens,
            boolean warningsAsErrors,
            ModelFinality modelFinality,
            BeanConstructor beanConstructor,
            InputStyle inputStyle,
            List<String> openInterfaceTypes,
            String referenceDirectory,
            boolean refresh,
            Map<String, String> dataLoaderParameters) {
        this(language, mode, compatibility, packageName, modelPackage, resolverPackage, namesPackage, generatedAnnotation, modelStyle, interfaceTypes, sealedAbstractTypes, inputOmission, omissionFields, typeNamePrefix, typeNameSuffix, nullableAnnotation, rootContracts, contractNameTemplate, typeContractNameTemplate, kotlinSuspend, subscriptionReturnType, resolverReturnType, asyncResolverFields, environmentParameter, throwsException, optionalForNullable, dataFetcherResultFields, directiveAnnotations, contractAnnotations, modelAnnotations, modelInterfaces, typeContracts, resolverFields, parameterizedFieldResolvers, interfaceContracts, typeMappings, typeMappingsFromDependencies, scalarWireForms, unmappedScalars, scalarCodecs, identifierMappings, nameConstants, includes, excludes, commentsAsDescriptions, operationIncludes, operationExcludes, generateInterface, clientStyle, clientPackageLayout, operationPackages, typePackage, fragmentPackage, clientInterface, clientId, clientSchema, duplicateTypes, duplicateOperations, deprecatedRequiredInputs, generateBindingIndex, schemaMaxTokens, warningsAsErrors, modelFinality, beanConstructor, inputStyle, openInterfaceTypes, referenceDirectory, refresh, dataLoaderParameters, ScalarCompatibility.NONE, false, "", InterfaceAccessors.FOLLOW_MODEL_STYLE);
    }

    /**
     * Creates the options without {@code dataLoaderParameters}, which is empty.
     *
     * @deprecated the canonical constructor before {@code dataLoaderParameters} was added; use
     *             {@link #builder()} or the canonical constructor
     */
    @Deprecated
    public Options(
            Language language,
            Mode mode,
            Compatibility compatibility,
            String packageName,
            String modelPackage,
            String resolverPackage,
            String namesPackage,
            String generatedAnnotation,
            ModelStyle modelStyle,
            List<String> interfaceTypes,
            SealedAbstractTypes sealedAbstractTypes,
            InputOmission inputOmission,
            List<String> omissionFields,
            String typeNamePrefix,
            String typeNameSuffix,
            String nullableAnnotation,
            RootContracts rootContracts,
            String contractNameTemplate,
            String typeContractNameTemplate,
            boolean kotlinSuspend,
            String subscriptionReturnType,
            String resolverReturnType,
            List<String> asyncResolverFields,
            boolean environmentParameter,
            boolean throwsException,
            boolean optionalForNullable,
            List<String> dataFetcherResultFields,
            Map<String, String> directiveAnnotations,
            List<String> contractAnnotations,
            List<String> modelAnnotations,
            List<String> modelInterfaces,
            TypeContracts typeContracts,
            List<String> resolverFields,
            boolean parameterizedFieldResolvers,
            boolean interfaceContracts,
            Map<String, String> typeMappings,
            boolean typeMappingsFromDependencies,
            Map<String, String> scalarWireForms,
            UnmappedScalars unmappedScalars,
            Map<String, String> scalarCodecs,
            Map<String, String> identifierMappings,
            NameConstants nameConstants,
            List<String> includes,
            List<String> excludes,
            boolean commentsAsDescriptions,
            List<String> operationIncludes,
            List<String> operationExcludes,
            boolean generateInterface,
            ClientStyle clientStyle,
            ClientPackageLayout clientPackageLayout,
            OperationPackages operationPackages,
            String typePackage,
            String fragmentPackage,
            String clientInterface,
            String clientId,
            String clientSchema,
            DuplicateTypes duplicateTypes,
            DuplicateOperations duplicateOperations,
            DeprecatedRequiredInputs deprecatedRequiredInputs,
            boolean generateBindingIndex,
            Integer schemaMaxTokens,
            boolean warningsAsErrors,
            ModelFinality modelFinality,
            BeanConstructor beanConstructor,
            InputStyle inputStyle,
            List<String> openInterfaceTypes,
            String referenceDirectory,
            boolean refresh) {
        this(language, mode, compatibility, packageName, modelPackage, resolverPackage, namesPackage, generatedAnnotation, modelStyle, interfaceTypes, sealedAbstractTypes, inputOmission, omissionFields, typeNamePrefix, typeNameSuffix, nullableAnnotation, rootContracts, contractNameTemplate, typeContractNameTemplate, kotlinSuspend, subscriptionReturnType, resolverReturnType, asyncResolverFields, environmentParameter, throwsException, optionalForNullable, dataFetcherResultFields, directiveAnnotations, contractAnnotations, modelAnnotations, modelInterfaces, typeContracts, resolverFields, parameterizedFieldResolvers, interfaceContracts, typeMappings, typeMappingsFromDependencies, scalarWireForms, unmappedScalars, scalarCodecs, identifierMappings, nameConstants, includes, excludes, commentsAsDescriptions, operationIncludes, operationExcludes, generateInterface, clientStyle, clientPackageLayout, operationPackages, typePackage, fragmentPackage, clientInterface, clientId, clientSchema, duplicateTypes, duplicateOperations, deprecatedRequiredInputs, generateBindingIndex, schemaMaxTokens, warningsAsErrors, modelFinality, beanConstructor, inputStyle, openInterfaceTypes, referenceDirectory, refresh, Map.of(), ScalarCompatibility.NONE, false, "", InterfaceAccessors.FOLLOW_MODEL_STYLE);
    }

    /**
     * Creates the options without {@code warningsAsErrors}, which is {@code false}.
     *
     * @deprecated use the constructor that takes {@code warningsAsErrors}, or {@link #builder()}
     */
    @Deprecated
    public Options(Language language,
                   Mode mode,
                   Compatibility compatibility,
                   String packageName,
                   String modelPackage,
                   String resolverPackage,
                   String namesPackage,
                   String generatedAnnotation,
                   ModelStyle modelStyle,
                   List<String> interfaceTypes,
                   SealedAbstractTypes sealedAbstractTypes,
                   InputOmission inputOmission,
                   List<String> omissionFields,
                   String typeNamePrefix,
                   String typeNameSuffix,
                   String nullableAnnotation,
                   RootContracts rootContracts,
                   String contractNameTemplate,
                   String typeContractNameTemplate,
                   boolean kotlinSuspend,
                   String subscriptionReturnType,
                   String resolverReturnType,
                   List<String> asyncResolverFields,
                   boolean environmentParameter,
                   boolean throwsException,
                   boolean optionalForNullable,
                   List<String> dataFetcherResultFields,
                   Map<String, String> directiveAnnotations,
                   List<String> contractAnnotations,
                   List<String> modelAnnotations,
                   List<String> modelInterfaces,
                   TypeContracts typeContracts,
                   List<String> resolverFields,
                   boolean parameterizedFieldResolvers,
                   boolean interfaceContracts,
                   Map<String, String> typeMappings,
                   boolean typeMappingsFromDependencies,
                   Map<String, String> scalarWireForms,
                   UnmappedScalars unmappedScalars,
                   Map<String, String> scalarCodecs,
                   Map<String, String> identifierMappings,
                   NameConstants nameConstants,
                   List<String> includes,
                   List<String> excludes,
                   boolean commentsAsDescriptions,
                   List<String> operationIncludes,
                   List<String> operationExcludes,
                   boolean generateInterface,
                   ClientStyle clientStyle,
                   ClientPackageLayout clientPackageLayout,
                   OperationPackages operationPackages,
                   String typePackage,
                   String fragmentPackage,
                   String clientInterface,
                   String clientId,
                   String clientSchema,
                   DuplicateTypes duplicateTypes,
                   DuplicateOperations duplicateOperations,
                   DeprecatedRequiredInputs deprecatedRequiredInputs,
                   boolean generateBindingIndex,
                   Integer schemaMaxTokens) {
        this(language, mode, compatibility, packageName, modelPackage, resolverPackage, namesPackage, generatedAnnotation, modelStyle, interfaceTypes, sealedAbstractTypes, inputOmission, omissionFields, typeNamePrefix, typeNameSuffix, nullableAnnotation, rootContracts, contractNameTemplate, typeContractNameTemplate, kotlinSuspend, subscriptionReturnType, resolverReturnType, asyncResolverFields, environmentParameter, throwsException, optionalForNullable, dataFetcherResultFields, directiveAnnotations, contractAnnotations, modelAnnotations, modelInterfaces, typeContracts, resolverFields, parameterizedFieldResolvers, interfaceContracts, typeMappings, typeMappingsFromDependencies, scalarWireForms, unmappedScalars, scalarCodecs, identifierMappings, nameConstants, includes, excludes, commentsAsDescriptions, operationIncludes, operationExcludes, generateInterface, clientStyle, clientPackageLayout, operationPackages, typePackage, fragmentPackage, clientInterface, clientId, clientSchema, duplicateTypes, duplicateOperations, deprecatedRequiredInputs, generateBindingIndex, schemaMaxTokens, false, ModelFinality.FINAL, BeanConstructor.NONE, InputStyle.RECORD, List.of(), null, false, Map.of(), ScalarCompatibility.NONE, false, "", InterfaceAccessors.FOLLOW_MODEL_STYLE);
    }

    /**
     * Creates the options without {@code modelFinality}, {@code beanConstructor} and {@code inputStyle}, which take their defaults.
     *
     * @deprecated use the constructor that takes {@code modelFinality}, {@code beanConstructor} and {@code inputStyle}, or {@link #builder()}
     */
    @Deprecated
    public Options(Language language,
                   Mode mode,
                   Compatibility compatibility,
                   String packageName,
                   String modelPackage,
                   String resolverPackage,
                   String namesPackage,
                   String generatedAnnotation,
                   ModelStyle modelStyle,
                   List<String> interfaceTypes,
                   SealedAbstractTypes sealedAbstractTypes,
                   InputOmission inputOmission,
                   List<String> omissionFields,
                   String typeNamePrefix,
                   String typeNameSuffix,
                   String nullableAnnotation,
                   RootContracts rootContracts,
                   String contractNameTemplate,
                   String typeContractNameTemplate,
                   boolean kotlinSuspend,
                   String subscriptionReturnType,
                   String resolverReturnType,
                   List<String> asyncResolverFields,
                   boolean environmentParameter,
                   boolean throwsException,
                   boolean optionalForNullable,
                   List<String> dataFetcherResultFields,
                   Map<String, String> directiveAnnotations,
                   List<String> contractAnnotations,
                   List<String> modelAnnotations,
                   List<String> modelInterfaces,
                   TypeContracts typeContracts,
                   List<String> resolverFields,
                   boolean parameterizedFieldResolvers,
                   boolean interfaceContracts,
                   Map<String, String> typeMappings,
                   boolean typeMappingsFromDependencies,
                   Map<String, String> scalarWireForms,
                   UnmappedScalars unmappedScalars,
                   Map<String, String> scalarCodecs,
                   Map<String, String> identifierMappings,
                   NameConstants nameConstants,
                   List<String> includes,
                   List<String> excludes,
                   boolean commentsAsDescriptions,
                   List<String> operationIncludes,
                   List<String> operationExcludes,
                   boolean generateInterface,
                   ClientStyle clientStyle,
                   ClientPackageLayout clientPackageLayout,
                   OperationPackages operationPackages,
                   String typePackage,
                   String fragmentPackage,
                   String clientInterface,
                   String clientId,
                   String clientSchema,
                   DuplicateTypes duplicateTypes,
                   DuplicateOperations duplicateOperations,
                   DeprecatedRequiredInputs deprecatedRequiredInputs,
                   boolean generateBindingIndex,
                   Integer schemaMaxTokens,
                   boolean warningsAsErrors) {
        this(language, mode, compatibility, packageName, modelPackage, resolverPackage, namesPackage, generatedAnnotation, modelStyle, interfaceTypes, sealedAbstractTypes, inputOmission, omissionFields, typeNamePrefix, typeNameSuffix, nullableAnnotation, rootContracts, contractNameTemplate, typeContractNameTemplate, kotlinSuspend, subscriptionReturnType, resolverReturnType, asyncResolverFields, environmentParameter, throwsException, optionalForNullable, dataFetcherResultFields, directiveAnnotations, contractAnnotations, modelAnnotations, modelInterfaces, typeContracts, resolverFields, parameterizedFieldResolvers, interfaceContracts, typeMappings, typeMappingsFromDependencies, scalarWireForms, unmappedScalars, scalarCodecs, identifierMappings, nameConstants, includes, excludes, commentsAsDescriptions, operationIncludes, operationExcludes, generateInterface, clientStyle, clientPackageLayout, operationPackages, typePackage, fragmentPackage, clientInterface, clientId, clientSchema, duplicateTypes, duplicateOperations, deprecatedRequiredInputs, generateBindingIndex, schemaMaxTokens, warningsAsErrors, ModelFinality.FINAL, BeanConstructor.NONE, InputStyle.RECORD, List.of(), null, false, Map.of(), ScalarCompatibility.NONE, false, "", InterfaceAccessors.FOLLOW_MODEL_STYLE);
    }

    /**
     * Creates the options without {@code beanConstructor} and {@code inputStyle}, which take their defaults.
     *
     * @deprecated use the constructor that takes {@code beanConstructor} and {@code inputStyle}, or {@link #builder()}
     */
    @Deprecated
    public Options(Language language,
                   Mode mode,
                   Compatibility compatibility,
                   String packageName,
                   String modelPackage,
                   String resolverPackage,
                   String namesPackage,
                   String generatedAnnotation,
                   ModelStyle modelStyle,
                   List<String> interfaceTypes,
                   SealedAbstractTypes sealedAbstractTypes,
                   InputOmission inputOmission,
                   List<String> omissionFields,
                   String typeNamePrefix,
                   String typeNameSuffix,
                   String nullableAnnotation,
                   RootContracts rootContracts,
                   String contractNameTemplate,
                   String typeContractNameTemplate,
                   boolean kotlinSuspend,
                   String subscriptionReturnType,
                   String resolverReturnType,
                   List<String> asyncResolverFields,
                   boolean environmentParameter,
                   boolean throwsException,
                   boolean optionalForNullable,
                   List<String> dataFetcherResultFields,
                   Map<String, String> directiveAnnotations,
                   List<String> contractAnnotations,
                   List<String> modelAnnotations,
                   List<String> modelInterfaces,
                   TypeContracts typeContracts,
                   List<String> resolverFields,
                   boolean parameterizedFieldResolvers,
                   boolean interfaceContracts,
                   Map<String, String> typeMappings,
                   boolean typeMappingsFromDependencies,
                   Map<String, String> scalarWireForms,
                   UnmappedScalars unmappedScalars,
                   Map<String, String> scalarCodecs,
                   Map<String, String> identifierMappings,
                   NameConstants nameConstants,
                   List<String> includes,
                   List<String> excludes,
                   boolean commentsAsDescriptions,
                   List<String> operationIncludes,
                   List<String> operationExcludes,
                   boolean generateInterface,
                   ClientStyle clientStyle,
                   ClientPackageLayout clientPackageLayout,
                   OperationPackages operationPackages,
                   String typePackage,
                   String fragmentPackage,
                   String clientInterface,
                   String clientId,
                   String clientSchema,
                   DuplicateTypes duplicateTypes,
                   DuplicateOperations duplicateOperations,
                   DeprecatedRequiredInputs deprecatedRequiredInputs,
                   boolean generateBindingIndex,
                   Integer schemaMaxTokens,
                   boolean warningsAsErrors,
                   ModelFinality modelFinality) {
        this(language, mode, compatibility, packageName, modelPackage, resolverPackage, namesPackage, generatedAnnotation, modelStyle, interfaceTypes, sealedAbstractTypes, inputOmission, omissionFields, typeNamePrefix, typeNameSuffix, nullableAnnotation, rootContracts, contractNameTemplate, typeContractNameTemplate, kotlinSuspend, subscriptionReturnType, resolverReturnType, asyncResolverFields, environmentParameter, throwsException, optionalForNullable, dataFetcherResultFields, directiveAnnotations, contractAnnotations, modelAnnotations, modelInterfaces, typeContracts, resolverFields, parameterizedFieldResolvers, interfaceContracts, typeMappings, typeMappingsFromDependencies, scalarWireForms, unmappedScalars, scalarCodecs, identifierMappings, nameConstants, includes, excludes, commentsAsDescriptions, operationIncludes, operationExcludes, generateInterface, clientStyle, clientPackageLayout, operationPackages, typePackage, fragmentPackage, clientInterface, clientId, clientSchema, duplicateTypes, duplicateOperations, deprecatedRequiredInputs, generateBindingIndex, schemaMaxTokens, warningsAsErrors, modelFinality, BeanConstructor.NONE, InputStyle.RECORD, List.of(), null, false, Map.of(), ScalarCompatibility.NONE, false, "", InterfaceAccessors.FOLLOW_MODEL_STYLE);
    }


    /**
     * Creates the options, keeping immutable copies of the lists and the map.
     */
    public Options {
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(compatibility, "compatibility");
        Objects.requireNonNull(packageName, "packageName");
        Objects.requireNonNull(modelPackage, "modelPackage");
        Objects.requireNonNull(resolverPackage, "resolverPackage");
        Objects.requireNonNull(namesPackage, "namesPackage");
        Objects.requireNonNull(generatedAnnotation, "generatedAnnotation");
        Objects.requireNonNull(modelStyle, "modelStyle");
        Objects.requireNonNull(sealedAbstractTypes, "sealedAbstractTypes");
        Objects.requireNonNull(rootContracts, "rootContracts");
        Objects.requireNonNull(typeContracts, "typeContracts");
        Objects.requireNonNull(inputOmission, "inputOmission");
        Objects.requireNonNull(beanConstructor, "beanConstructor");
        Objects.requireNonNull(inputStyle, "inputStyle");
        Objects.requireNonNull(openInterfaceTypes, "openInterfaceTypes");
        Objects.requireNonNull(typeNamePrefix, "typeNamePrefix");
        Objects.requireNonNull(typeNameSuffix, "typeNameSuffix");
        Objects.requireNonNull(nullableAnnotation, "nullableAnnotation");
        Objects.requireNonNull(contractNameTemplate, "contractNameTemplate");
        Objects.requireNonNull(typeContractNameTemplate, "typeContractNameTemplate");
        Objects.requireNonNull(subscriptionReturnType, "subscriptionReturnType");
        Objects.requireNonNull(resolverReturnType, "resolverReturnType");
        Objects.requireNonNull(nameConstants, "nameConstants");
        Objects.requireNonNull(clientStyle, "clientStyle");
        Objects.requireNonNull(clientPackageLayout, "clientPackageLayout");
        Objects.requireNonNull(operationPackages, "operationPackages");
        Objects.requireNonNull(typePackage, "typePackage");
        Objects.requireNonNull(fragmentPackage, "fragmentPackage");
        Objects.requireNonNull(clientInterface, "clientInterface");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(clientSchema, "clientSchema");
        Objects.requireNonNull(clientClass, "clientClass");
        Objects.requireNonNull(duplicateTypes, "duplicateTypes");
        Objects.requireNonNull(duplicateOperations, "duplicateOperations");
        Objects.requireNonNull(deprecatedRequiredInputs, "deprecatedRequiredInputs");
        Objects.requireNonNull(modelFinality, "modelFinality");
        interfaceTypes = List.copyOf(interfaceTypes);
        openInterfaceTypes = List.copyOf(openInterfaceTypes);
        omissionFields = List.copyOf(omissionFields);
        resolverFields = List.copyOf(resolverFields);
        asyncResolverFields = List.copyOf(asyncResolverFields);
        dataFetcherResultFields = List.copyOf(dataFetcherResultFields);
        contractAnnotations = List.copyOf(contractAnnotations);
        modelAnnotations = List.copyOf(modelAnnotations);
        modelInterfaces = List.copyOf(modelInterfaces);
        directiveAnnotations = Collections.unmodifiableMap(new LinkedHashMap<>(directiveAnnotations));
        directiveAnnotations.forEach((key, value) -> {
            Objects.requireNonNull(key, "directiveAnnotations key");
            Objects.requireNonNull(value, "directiveAnnotations value");
        });
        includes = List.copyOf(includes);
        excludes = List.copyOf(excludes);
        operationIncludes = List.copyOf(operationIncludes);
        operationExcludes = List.copyOf(operationExcludes);
        typeMappings = Collections.unmodifiableMap(new LinkedHashMap<>(typeMappings));
        scalarWireForms = Collections.unmodifiableMap(new LinkedHashMap<>(scalarWireForms));
        scalarWireForms.forEach((key, value) -> {
            Objects.requireNonNull(key, "scalarWireForms key");
            Objects.requireNonNull(value, "scalarWireForms value");
        });
        Objects.requireNonNull(unmappedScalars, "unmappedScalars");
        Objects.requireNonNull(scalarCompatibility, "scalarCompatibility");
        Objects.requireNonNull(interfaceAccessors, "interfaceAccessors");
        scalarCodecs = Collections.unmodifiableMap(new LinkedHashMap<>(scalarCodecs));
        scalarCodecs.forEach((key, value) -> {
            Objects.requireNonNull(key, "scalarCodecs key");
            Objects.requireNonNull(value, "scalarCodecs value");
        });
        identifierMappings = Collections.unmodifiableMap(new LinkedHashMap<>(identifierMappings));
        dataLoaderParameters = Collections.unmodifiableMap(new LinkedHashMap<>(dataLoaderParameters));
        dataLoaderParameters.forEach((key, value) -> {
            Objects.requireNonNull(key, "dataLoaderParameters key");
            Objects.requireNonNull(value, "dataLoaderParameters value");
        });
        identifierMappings.forEach((key, value) -> {
            Objects.requireNonNull(key, "identifierMappings key");
            Objects.requireNonNull(value, "identifierMappings value");
        });
        typeMappings.forEach((key, value) -> {
            Objects.requireNonNull(key, "typeMappings key");
            Objects.requireNonNull(value, "typeMappings value");
        });
    }

    /**
     * The default {@code nullableAnnotation} of a mode for the languages other than Groovy, which is the same in both modes.
     *
     * @param mode the mode
     * @return the class name
     */
    public static String defaultNullableAnnotation(Mode mode) {
        return DEFAULT_CLIENT_NULLABLE_ANNOTATION;
    }

    /**
     * The default {@code nullableAnnotation} of a language and a mode: {@link #DEFAULT_GROOVY_NULLABLE_ANNOTATION} for Groovy, whose
     * output is compiled through Java stubs, and {@link #DEFAULT_CLIENT_NULLABLE_ANNOTATION} for the others.
     *
     * @param language the language
     * @param mode     the mode
     * @return the class name
     */
    public static String defaultNullableAnnotation(Language language, Mode mode) {
        return language == Language.GROOVY ? DEFAULT_GROOVY_NULLABLE_ANNOTATION : defaultNullableAnnotation(mode);
    }

    /**
     * A builder that starts with the defaults. Set {@code packageName}, which has none.
     *
     * @return the builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * A builder that starts with the values of these options.
     *
     * @return the builder
     */
    public Builder toBuilder() {
        return new Builder()
                .language(language).mode(mode).compatibility(compatibility).packageName(packageName).modelPackage(modelPackage)
                .resolverPackage(resolverPackage).namesPackage(namesPackage).generatedAnnotation(generatedAnnotation)
                .modelStyle(modelStyle).interfaceTypes(interfaceTypes).sealedAbstractTypes(sealedAbstractTypes)
                .inputOmission(inputOmission).omissionFields(omissionFields).typeNamePrefix(typeNamePrefix)
                .typeNameSuffix(typeNameSuffix).nullableAnnotation(nullableAnnotation).rootContracts(rootContracts)
                .contractNameTemplate(contractNameTemplate).typeContractNameTemplate(typeContractNameTemplate)
                .kotlinSuspend(kotlinSuspend)
                .subscriptionReturnType(subscriptionReturnType).resolverReturnType(resolverReturnType)
                .asyncResolverFields(asyncResolverFields).environmentParameter(environmentParameter)
                .throwsException(throwsException).optionalForNullable(optionalForNullable)
                .dataFetcherResultFields(dataFetcherResultFields).directiveAnnotations(directiveAnnotations)
                .contractAnnotations(contractAnnotations).modelAnnotations(modelAnnotations)
                .modelInterfaces(modelInterfaces).typeContracts(typeContracts)
                .resolverFields(resolverFields).parameterizedFieldResolvers(parameterizedFieldResolvers)
                .interfaceContracts(interfaceContracts).typeMappings(typeMappings)
                .typeMappingsFromDependencies(typeMappingsFromDependencies).scalarWireForms(scalarWireForms)
                .unmappedScalars(unmappedScalars).scalarCodecs(scalarCodecs)
                .identifierMappings(identifierMappings)
                .nameConstants(nameConstants)
                .includes(includes).excludes(excludes).commentsAsDescriptions(commentsAsDescriptions)
                .operationIncludes(operationIncludes).operationExcludes(operationExcludes)
                .generateInterface(generateInterface).generateClientClass(generateClientClass).clientClass(clientClass).clientStyle(clientStyle).clientPackageLayout(clientPackageLayout)
                .operationPackages(operationPackages).typePackage(typePackage).fragmentPackage(fragmentPackage)
                .clientInterface(clientInterface).clientId(clientId)
                .clientSchema(clientSchema).duplicateTypes(duplicateTypes).duplicateOperations(duplicateOperations)
                .deprecatedRequiredInputs(deprecatedRequiredInputs).generateBindingIndex(generateBindingIndex).schemaMaxTokens(schemaMaxTokens)
                .warningsAsErrors(warningsAsErrors)
                .modelFinality(modelFinality)
                .beanConstructor(beanConstructor).inputStyle(inputStyle)
                .openInterfaceTypes(openInterfaceTypes)
                .referenceDirectory(referenceDirectory).refresh(refresh)
                .dataLoaderParameters(dataLoaderParameters)
                .scalarCompatibility(scalarCompatibility).interfaceAccessors(interfaceAccessors);
    }

    /**
     * The simple name of the generated client class: {@code clientClass}, or {@code clientInterface} followed by {@code Operations} when it is
     * empty.
     *
     * @return the simple name
     */
    public String effectiveClientClass() {
        return clientClass.isEmpty() ? clientInterface + DEFAULT_CLIENT_CLASS_SUFFIX : clientClass;
    }

    /**
     * The package of the model types: {@code modelPackage}, or {@code <packageName>.model} when it is empty.
     *
     * @return the package
     */
    public String effectiveModelPackage() {
        return modelPackage.isEmpty() ? packageName + ".model" : modelPackage;
    }

    /**
     * The package of the inputs, enums and scalar codecs of a client: {@code modelPackage} for the layout {@code FLAT}, and for
     * {@code SPLIT} {@code typePackage}, or {@code <modelPackage>.type} when it is empty. The other modes and styles write one package,
     * so it is the model package there.
     *
     * @return the package
     */
    public String effectiveTypePackage() {
        return clientPackageLayout == ClientPackageLayout.FLAT ? effectiveModelPackage()
                : typePackage.isEmpty() ? effectiveModelPackage() + ".type" : typePackage;
    }

    /**
     * The package of the fragments of a client: {@code modelPackage} for the layout {@code FLAT}, and for {@code SPLIT}
     * {@code fragmentPackage}, or {@code <modelPackage>.fragment} when it is empty.
     *
     * @return the package
     */
    public String effectiveFragmentPackage() {
        return clientPackageLayout == ClientPackageLayout.FLAT ? effectiveModelPackage()
                : fragmentPackage.isEmpty() ? effectiveModelPackage() + ".fragment" : fragmentPackage;
    }

    /**
     * The package of the resolver contracts: {@code resolverPackage}, or {@code <packageName>.resolver} when it is empty.
     *
     * @return the package
     */
    public String effectiveResolverPackage() {
        return resolverPackage.isEmpty() ? packageName + ".resolver" : resolverPackage;
    }

    /**
     * The package of the name constants: {@code namesPackage}, or {@code <packageName>.names} when it is empty.
     *
     * @return the package
     */
    public String effectiveNamesPackage() {
        return namesPackage.isEmpty() ? packageName + ".names" : namesPackage;
    }

    /**
     * The string form of these options: only the values that differ from the default, sorted by key. See the description of this
     * record for the form of each component.
     *
     * @return an immutable map that {@link #fromMap(Map)} reads back to equal options
     */
    public Map<String, String> toMap() {
        return OptionsForm.toMap(this);
    }

    /**
     * Reads options from their string form. A key that is absent has its default. An unknown key, a value that does not parse (the
     * diagnostic lists the valid constants of an enum) and an incomplete list each give a diagnostic that names the option, and the
     * option keeps its default. The result does not validate the combinations; call {@link #validate()} for that.
     *
     * @param map the string form, as {@link #toMap()} writes it
     * @return the options and the diagnostics
     */
    public static OptionsResult fromMap(Map<String, String> map) {
        return OptionsForm.fromMap(map);
    }

    /**
     * Checks the values and the combinations of these options. It never throws for an invalid value.
     *
     * @return the diagnostics, each naming an option, in a stable order; empty when the options are valid
     */
    public List<Diagnostic> validate() {
        return OptionsValidator.validate(this);
    }

    /**
     * A builder of {@link Options}. A value that is not set has its default.
     */
    public static final class Builder {

        private Language language = Language.JAVA;
        private Mode mode = Mode.SERVER;
        private Compatibility compatibility = Compatibility.NONE;
        private String packageName = "";
        private String modelPackage = "";
        private String resolverPackage = "";
        private String namesPackage = "";
        private String generatedAnnotation = DEFAULT_GENERATED_ANNOTATION;
        private ModelStyle modelStyle;
        private List<String> interfaceTypes = List.of();
        private SealedAbstractTypes sealedAbstractTypes = SealedAbstractTypes.AUTO;
        private InputOmission inputOmission = InputOmission.NONE;
        private List<String> omissionFields = List.of();
        private String typeNamePrefix = "";
        private String typeNameSuffix = "";
        private String nullableAnnotation;
        private RootContracts rootContracts = RootContracts.PER_FIELD;
        private String contractNameTemplate = DEFAULT_CONTRACT_NAME_TEMPLATE;
        private String typeContractNameTemplate = "";
        private boolean kotlinSuspend;
        private String subscriptionReturnType = DEFAULT_SUBSCRIPTION_RETURN_TYPE;
        private String resolverReturnType;
        private List<String> asyncResolverFields = List.of();
        private Boolean environmentParameter;
        private Boolean throwsException;
        private boolean optionalForNullable;
        private List<String> dataFetcherResultFields = List.of();
        private Map<String, String> directiveAnnotations = Map.of();
        private List<String> contractAnnotations = List.of();
        private List<String> modelAnnotations = List.of();
        private List<String> modelInterfaces = List.of();
        private TypeContracts typeContracts = TypeContracts.PER_TYPE;
        private List<String> resolverFields = List.of();
        private boolean parameterizedFieldResolvers = true;
        private boolean interfaceContracts;
        private Map<String, String> typeMappings = Map.of();
        private boolean typeMappingsFromDependencies = true;
        private Map<String, String> scalarWireForms = Map.of();
        private UnmappedScalars unmappedScalars;
        private Map<String, String> scalarCodecs = Map.of();
        private Map<String, String> identifierMappings = Map.of();
        private NameConstants nameConstants = NameConstants.FIELDS;
        private List<String> includes = DEFAULT_INCLUDES;
        private List<String> excludes = List.of();
        private boolean commentsAsDescriptions;
        private List<String> operationIncludes = DEFAULT_OPERATION_INCLUDES;
        private List<String> operationExcludes = List.of();
        private boolean generateInterface;
        private boolean generateClientClass;
        private String clientClass = "";
        private ClientStyle clientStyle;
        private ClientPackageLayout clientPackageLayout;
        private OperationPackages operationPackages;
        private String typePackage = "";
        private String fragmentPackage = "";
        private String clientInterface = DEFAULT_CLIENT_INTERFACE;
        private String clientId = "";
        private DuplicateTypes duplicateTypes = DuplicateTypes.ERROR;
        private DuplicateOperations duplicateOperations = DuplicateOperations.ERROR;
        private DeprecatedRequiredInputs deprecatedRequiredInputs;
        private Integer schemaMaxTokens;
        private ModelFinality modelFinality = ModelFinality.FINAL;
        private String clientSchema = "";
        private boolean generateBindingIndex;
        private boolean warningsAsErrors;
        private BeanConstructor beanConstructor = BeanConstructor.NONE;
        private InputStyle inputStyle = InputStyle.RECORD;
        private List<String> openInterfaceTypes = List.of();
        private String referenceDirectory;
        private boolean refresh;
        private Map<String, String> dataLoaderParameters = Map.of();
        private ScalarCompatibility scalarCompatibility = ScalarCompatibility.NONE;
        private InterfaceAccessors interfaceAccessors = InterfaceAccessors.FOLLOW_MODEL_STYLE;

        Builder() {
        }

        /**
         * Sets {@code language}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder language(Language value) {
            this.language = value;
            return this;
        }

        /**
         * Sets {@code mode}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder mode(Mode value) {
            this.mode = value;
            return this;
        }

        /**
         * Sets {@code compatibility}. The preset gives the defaults of {@code modelStyle}, {@code resolverReturnType},
         * {@code environmentParameter} and {@code throwsException} ({@code THIRD_PARTY_CODEGEN}), or of {@code clientStyle},
         * {@code clientPackageLayout}, {@code operationPackages}, {@code unmappedScalars} and {@code deprecatedRequiredInputs}
         * ({@code GENERATED_TYPES_CLIENT}); one of them that is set on this builder, in any order, wins.
         *
         * @param value the value
         * @return this builder
         */
        public Builder compatibility(Compatibility value) {
            this.compatibility = value;
            return this;
        }

        /**
         * Sets {@code packageName}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder packageName(String value) {
            this.packageName = value;
            return this;
        }

        /**
         * Sets {@code modelPackage}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder modelPackage(String value) {
            this.modelPackage = value;
            return this;
        }

        /**
         * Sets {@code resolverPackage}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder resolverPackage(String value) {
            this.resolverPackage = value;
            return this;
        }

        /**
         * Sets {@code namesPackage}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder namesPackage(String value) {
            this.namesPackage = value;
            return this;
        }

        /**
         * Sets {@code generatedAnnotation}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder generatedAnnotation(String value) {
            this.generatedAnnotation = value;
            return this;
        }

        /**
         * Sets {@code modelStyle}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder modelStyle(ModelStyle value) {
            this.modelStyle = value;
            return this;
        }

        /**
         * Sets {@code interfaceTypes}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder interfaceTypes(List<String> value) {
            this.interfaceTypes = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code sealedAbstractTypes}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder sealedAbstractTypes(SealedAbstractTypes value) {
            this.sealedAbstractTypes = value;
            return this;
        }

        /**
         * Sets {@code inputOmission}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder inputOmission(InputOmission value) {
            this.inputOmission = value;
            return this;
        }

        /**
         * Sets {@code omissionFields}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder omissionFields(List<String> value) {
            this.omissionFields = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code typeNamePrefix}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder typeNamePrefix(String value) {
            this.typeNamePrefix = value;
            return this;
        }

        /**
         * Sets {@code typeNameSuffix}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder typeNameSuffix(String value) {
            this.typeNameSuffix = value;
            return this;
        }

        /**
         * Sets {@code nullableAnnotation}. When it is never set, the default of the mode applies.
         *
         * @param value the value
         * @return this builder
         */
        public Builder nullableAnnotation(String value) {
            this.nullableAnnotation = value;
            return this;
        }

        /**
         * Sets {@code rootContracts}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder rootContracts(RootContracts value) {
            this.rootContracts = value;
            return this;
        }

        /**
         * Sets {@code contractNameTemplate}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder contractNameTemplate(String value) {
            this.contractNameTemplate = value;
            return this;
        }

        /**
         * Sets {@code typeContractNameTemplate}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder typeContractNameTemplate(String value) {
            this.typeContractNameTemplate = value;
            return this;
        }

        /**
         * Sets {@code kotlinSuspend}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder kotlinSuspend(boolean value) {
            this.kotlinSuspend = value;
            return this;
        }

        /**
         * Sets {@code subscriptionReturnType}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder subscriptionReturnType(String value) {
            this.subscriptionReturnType = value;
            return this;
        }

        /**
         * Sets {@code resolverReturnType}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder resolverReturnType(String value) {
            this.resolverReturnType = value;
            return this;
        }

        /**
         * Sets {@code asyncResolverFields}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder asyncResolverFields(List<String> value) {
            this.asyncResolverFields = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code environmentParameter}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder environmentParameter(boolean value) {
            this.environmentParameter = value;
            return this;
        }

        /**
         * Sets {@code throwsException}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder throwsException(boolean value) {
            this.throwsException = value;
            return this;
        }

        /**
         * Sets {@code optionalForNullable}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder optionalForNullable(boolean value) {
            this.optionalForNullable = value;
            return this;
        }

        /**
         * Sets {@code dataFetcherResultFields}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder dataFetcherResultFields(List<String> value) {
            this.dataFetcherResultFields = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code directiveAnnotations}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder directiveAnnotations(Map<String, String> value) {
            this.directiveAnnotations = new LinkedHashMap<>(value);
            return this;
        }

        /**
         * Sets {@code contractAnnotations}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder contractAnnotations(List<String> value) {
            this.contractAnnotations = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code modelAnnotations}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder modelAnnotations(List<String> value) {
            this.modelAnnotations = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code modelInterfaces}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder modelInterfaces(List<String> value) {
            this.modelInterfaces = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code typeContracts}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder typeContracts(TypeContracts value) {
            this.typeContracts = value;
            return this;
        }

        /**
         * Sets {@code resolverFields}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder resolverFields(List<String> value) {
            this.resolverFields = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code parameterizedFieldResolvers}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder parameterizedFieldResolvers(boolean value) {
            this.parameterizedFieldResolvers = value;
            return this;
        }

        /**
         * Sets {@code interfaceContracts}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder interfaceContracts(boolean value) {
            this.interfaceContracts = value;
            return this;
        }

        /**
         * Sets {@code typeMappings}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder typeMappings(Map<String, String> value) {
            this.typeMappings = new LinkedHashMap<>(value);
            return this;
        }

        /**
         * Sets {@code typeMappingsFromDependencies}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder typeMappingsFromDependencies(boolean value) {
            this.typeMappingsFromDependencies = value;
            return this;
        }

        /**
         * Sets {@code scalarWireForms}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder scalarWireForms(Map<String, String> value) {
            this.scalarWireForms = new LinkedHashMap<>(value);
            return this;
        }

        /**
         * Sets {@code unmappedScalars}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder unmappedScalars(UnmappedScalars value) {
            this.unmappedScalars = Objects.requireNonNull(value, "unmappedScalars");
            return this;
        }

        /**
         * Sets {@code scalarCodecs}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder scalarCodecs(Map<String, String> value) {
            this.scalarCodecs = new LinkedHashMap<>(value);
            return this;
        }

        /**
         * Sets {@code identifierMappings}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder identifierMappings(Map<String, String> value) {
            this.identifierMappings = new LinkedHashMap<>(value);
            return this;
        }

        /**
         * Sets {@code nameConstants}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder nameConstants(NameConstants value) {
            this.nameConstants = value;
            return this;
        }

        /**
         * Sets {@code includes}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder includes(List<String> value) {
            this.includes = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code excludes}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder excludes(List<String> value) {
            this.excludes = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code commentsAsDescriptions}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder commentsAsDescriptions(boolean value) {
            this.commentsAsDescriptions = value;
            return this;
        }

        /**
         * Sets {@code operationIncludes}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder operationIncludes(List<String> value) {
            this.operationIncludes = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code operationExcludes}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder operationExcludes(List<String> value) {
            this.operationExcludes = List.copyOf(value);
            return this;
        }

        /**
         * Sets {@code generateInterface}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder generateInterface(boolean value) {
            this.generateInterface = value;
            return this;
        }

        /**
         * Sets {@code generateClientClass}.
         *
         * @param value whether the client class is generated
         * @return this builder
         */
        public Builder generateClientClass(boolean value) {
            this.generateClientClass = value;
            return this;
        }

        /**
         * Sets {@code clientClass}.
         *
         * @param value the simple name of the client class, or the empty string for the default
         * @return this builder
         */
        public Builder clientClass(String value) {
            this.clientClass = value;
            return this;
        }

        /**
         * Sets {@code clientStyle}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder clientStyle(ClientStyle value) {
            this.clientStyle = value;
            return this;
        }

        /**
         * Sets {@code clientPackageLayout}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder clientPackageLayout(ClientPackageLayout value) {
            this.clientPackageLayout = value;
            return this;
        }

        /**
         * Sets {@code operationPackages}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder operationPackages(OperationPackages value) {
            this.operationPackages = value;
            return this;
        }

        /**
         * Sets {@code typePackage}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder typePackage(String value) {
            this.typePackage = value;
            return this;
        }

        /**
         * Sets {@code fragmentPackage}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder fragmentPackage(String value) {
            this.fragmentPackage = value;
            return this;
        }

        /**
         * Sets {@code clientInterface}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder clientInterface(String value) {
            this.clientInterface = value;
            return this;
        }

        /**
         * Sets {@code clientId}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder clientId(String value) {
            this.clientId = value;
            return this;
        }

        /**
         * Sets {@code clientSchema}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder clientSchema(String value) {
            this.clientSchema = value;
            return this;
        }

        /**
         * Sets {@code duplicateTypes}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder duplicateTypes(DuplicateTypes value) {
            this.duplicateTypes = value;
            return this;
        }

        /**
         * Sets {@code duplicateOperations}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder duplicateOperations(DuplicateOperations value) {
            this.duplicateOperations = value;
            return this;
        }

        /**
         * Sets {@code deprecatedRequiredInputs}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder deprecatedRequiredInputs(DeprecatedRequiredInputs value) {
            this.deprecatedRequiredInputs = value;
            return this;
        }

        /**
         * Sets {@code generateBindingIndex}.
         *
         * @param value whether server codegen emits compiled bindings
         * @return this builder
         */
        public Builder generateBindingIndex(boolean value) {
            this.generateBindingIndex = value;
            return this;
        }

        /**
         * Sets {@code warningsAsErrors}.
         *
         * @param value whether every warning is promoted to an error
         * @return this builder
         */
        public Builder warningsAsErrors(boolean value) {
            this.warningsAsErrors = value;
            return this;
        }

        /**
         * Sets {@code modelFinality}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder modelFinality(ModelFinality value) {
            this.modelFinality = value;
            return this;
        }

        /**
         * Sets {@code schemaMaxTokens}.
         *
         * @param value the value, or {@code null} for the default limit of the SDL parser
         * @return this builder
         */
        public Builder schemaMaxTokens(Integer value) {
            this.schemaMaxTokens = value;
            return this;
        }

        /**
         * Sets {@code beanConstructor}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder beanConstructor(BeanConstructor value) {
            this.beanConstructor = value;
            return this;
        }

        /**
         * Sets {@code inputStyle}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder inputStyle(InputStyle value) {
            this.inputStyle = value;
            return this;
        }

        /**
         * Sets {@code openInterfaceTypes}.
         *
         * @param value the value
         * @return this builder
         */
        public Builder openInterfaceTypes(List<String> value) {
            this.openInterfaceTypes = value;
            return this;
        }

        /**
         * Sets {@code referenceDirectory}.
         *
         * @param value the directory, or {@code null}
         * @return this builder
         */
        public Builder referenceDirectory(String value) {
            this.referenceDirectory = value;
            return this;
        }

        /**
         * Sets {@code refresh}.
         *
         * @param value whether to rewrite the reference directory
         * @return this builder
         */
        public Builder refresh(boolean value) {
            this.refresh = value;
            return this;
        }

        /**
         * Sets {@code dataLoaderParameters}.
         *
         * @param value the {@code loaderName<Key, Value>} of a field, keyed by {@code Type.field}
         * @return this builder
         */
        public Builder dataLoaderParameters(Map<String, String> value) {
            this.dataLoaderParameters = new LinkedHashMap<>(value);
            return this;
        }

        /**
         * Sets {@code scalarCompatibility}.
         *
         * @param value the wire profile of the date and time scalars of a client
         * @return this builder
         */
        public Builder scalarCompatibility(ScalarCompatibility value) {
            this.scalarCompatibility = value;
            return this;
        }

        /**
         * Sets {@code interfaceAccessors}.
         *
         * @param value the accessor names of an object type generated as an interface
         * @return this builder
         */
        public Builder interfaceAccessors(InterfaceAccessors value) {
            this.interfaceAccessors = value;
            return this;
        }

        /**
         * Builds the options.
         *
         * @return the options
         */
        public Options build() {
            String nullable = nullableAnnotation != null ? nullableAnnotation : defaultNullableAnnotation(language, mode);
            boolean preset = compatibility == Compatibility.THIRD_PARTY_CODEGEN;
            boolean typesClient = compatibility == Compatibility.GENERATED_TYPES_CLIENT;
            ModelStyle style = modelStyle != null ? modelStyle : preset ? ModelStyle.BEAN : ModelStyle.RECORD;
            String returned = resolverReturnType != null ? resolverReturnType
                    : preset ? RESOLVER_RETURN_COMPLETION_STAGE : RESOLVER_RETURN_PLAIN;
            boolean environment = environmentParameter != null ? environmentParameter : preset;
            boolean throwing = throwsException != null ? throwsException : preset;
            ClientStyle clientStyleValue = clientStyle != null ? clientStyle : typesClient ? ClientStyle.APOLLO_LEGACY : ClientStyle.DEFAULT;
            ClientPackageLayout layout = clientPackageLayout != null ? clientPackageLayout
                    : typesClient ? ClientPackageLayout.SPLIT : ClientPackageLayout.FLAT;
            OperationPackages packages = operationPackages != null ? operationPackages
                    : typesClient ? OperationPackages.SOURCE : OperationPackages.MODEL;
            UnmappedScalars unmapped = unmappedScalars != null ? unmappedScalars : typesClient ? UnmappedScalars.OBJECT : UnmappedScalars.ERROR;
            DeprecatedRequiredInputs deprecated = deprecatedRequiredInputs != null ? deprecatedRequiredInputs
                    : typesClient ? DeprecatedRequiredInputs.ALLOW : DeprecatedRequiredInputs.ERROR;
            return new Options(language, mode, compatibility, packageName, modelPackage, resolverPackage, namesPackage, generatedAnnotation,
                    style, interfaceTypes, sealedAbstractTypes, inputOmission, omissionFields, typeNamePrefix, typeNameSuffix, nullable, rootContracts,
                    contractNameTemplate, typeContractNameTemplate, kotlinSuspend, subscriptionReturnType,
                    returned, asyncResolverFields, environment, throwing, optionalForNullable,
                    dataFetcherResultFields, directiveAnnotations, contractAnnotations, modelAnnotations, modelInterfaces, typeContracts, resolverFields, parameterizedFieldResolvers, interfaceContracts, typeMappings,
                    typeMappingsFromDependencies, scalarWireForms, unmapped, scalarCodecs, identifierMappings, nameConstants,
                    includes, excludes, commentsAsDescriptions, operationIncludes, operationExcludes,
                    generateInterface, clientStyleValue, layout, packages, typePackage, fragmentPackage, clientInterface, clientId,
                    clientSchema, duplicateTypes, duplicateOperations,
                    deprecated, generateBindingIndex, schemaMaxTokens, warningsAsErrors, modelFinality, beanConstructor, inputStyle, openInterfaceTypes, referenceDirectory, refresh, dataLoaderParameters, scalarCompatibility,
                    generateClientClass, clientClass, interfaceAccessors);
        }
    }
}
