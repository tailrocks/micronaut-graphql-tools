# micronaut-graphql-tools-codegen

Gradle project `:micronaut-graphql-tools-codegen`, folder `graphql-tools-codegen/`, artifact
`io.micronaut.graphql.tools:micronaut-graphql-tools-codegen`.

## Purpose

The code generator of the library, as a plain Java library: the Gradle plugin and the Maven plugin map their configuration one
to one onto it and add only wiring. This module holds the entry point, the options model, the diagnostics, the schema loader and
the intermediate representation (IR), including the operation IR of client mode. The Java emitter (`JavaEmitter`, behind the public `Emitter` interface) writes the
enums, the unions and interfaces (sealed interfaces), the object models (records, or mutable beans for `modelStyle` `BEAN`) and the input types (records, or beans for `inputStyle` `BEAN`) and the name constants of the IR; in client mode `ClientEmitter` writes the client models (see "Client models"). The same class is the Groovy emitter (`language` `GROOVY`, server mode only): the files are `.groovy`, every type has `@CompileStatic`, and `GroovyClasses` writes the models and the inputs as `@Canonical` classes with properties, because Micronaut's Groovy introspection builds no constructor and reads no accessor of a Groovy record (see the guide, "Groovy output"). The Kotlin emitter (`KotlinEmitter`, KotlinPoet) writes the same server artifacts as Kotlin: enum classes, sealed interfaces, data classes (or bean classes for `BEAN`), contracts and `object` name constants; client mode has no Kotlin output. Other languages produce no source file yet. The type mappings file is written for every run that has no errors: it checks the options, loads the schema files,
builds the IR and reports what is wrong.
Each package that holds a generated Java type gets a `package-info.java`; Kotlin has no such file.

## Responsibility

- `GraphQLCodeGenerator`: `GraphQLCodeGenerator.builder().withSchemaFiles(..).withOutputDirectory(..).withOptions(..).build().generate()`,
  which returns a `GenerationResult(files, diagnostics)`. It validates the options, loads the schema files and builds the IR
  (`toIr()` returns it). The schema is given as files, as a directory (`withSchemaDirectory`), or by default as
  `src/main/resources/graphql`.
- `IrBuilder` (package `schema`; `fromDirectory`, `fromFiles`, `fromSources`, each with an `OperationInput` overload for client mode): the two steps that turn schema text and `Options` into an `IrResult(ir,
  diagnostics, skippedFiles)`. The loader reads with the graphql-java parser only and merges; the rules lower the merged
  definitions into the IR. The packages `io.micronaut.graphql.tools.codegen.ir` and `ir.shared` hold the IR records and `IrSnapshot`, which prints an
  IR as the text that the golden tests compare.
- `Options`: one immutable record, the single source of truth for the options, with its Javadoc, defaults and builder. Schema
  files and the output directory are arguments of the generator builder, not options.
- The string form of the options, `Options.toMap()` and `Options.fromMap(Map<String,String>)`. A Gradle worker that runs the
  generator in its own class loader cannot take the enums or records of the plugin's class loader, so the plugin passes the
  map. `toMap()` lists only the values that differ from the default, in key order; `fromMap(toMap(options))` equals `options`.
- `Options.validate()` and `Options.fromMap`: both return `Diagnostic`s that name the option, and neither throws for an
  invalid value.
- The `checkNoBuildToolOrRuntimeDependency` task, part of `check`: it fails when a main classpath holds a Gradle, Maven or
  Micronaut runtime dependency, or another module of this repository.

- The golden harness, test code in `io.micronaut.graphql.tools.codegen.golden` (#192): `GoldenFiles` compares the files of a
  case, or an IR text, with `src/test/resources/golden/<case>/`; `Determinism` checks two runs, shuffled schema orders, `\n`
  line endings, no timestamp and a `@Generated` without a date; `InMemoryCompiler` compiles all files of a case in memory
  (`JavaInMemoryCompiler` with javac, `GroovyInMemoryCompiler` with groovyc, `KotlinInMemoryCompiler` with kotlinc in a process of its own, against the
  class path of the system property `codegen.server.classpath`). `./gradlew :micronaut-graphql-tools-codegen:test -PupdateGolden` rewrites the snapshots; review the diff and commit it.
  Keep the 1k-type compile out of the unit suites.


## Adding an emitter

An emitter implements `Emitter` (`getLanguage()` and `emit(Ir, Options)`): the input is the IR and the options that concern
emission, the output is `GeneratedFile`s (a path with `/` separators and the text), and no type of a source language appears in
the signature. An emitter writes the syntax of the IR nodes and makes no naming or mapping decision; the rules decided those
while lowering the schema. To add one for a language:

1. Write the class next to `JavaEmitter`, return its language from `getLanguage()` and sort the files by path.
2. Register it in `Emitters.forLanguage`; `GraphQLCodeGenerator` picks the emitter of the `language` option and writes no
   source file for a language without one.
3. Test it with the golden harness: `GoldenFiles.assertEmits(case, emitter, ir, options)` compares its files with
   `src/test/resources/golden/<case>/`, and the `InMemoryCompiler` of the language compiles them. The Java golden files stay
   as they are.

Not in this module: the Gradle plugin and the Maven plugin (`graphql-tools-maven-plugin`), and the emitters.

## Options

The names are in GraphQL vocabulary and do not reuse the options of the compile-time processor. The Javadoc of `Options` is the
reference; this is the summary.

| Option | String form | Default |
| --- | --- | --- |
| `language` | `JAVA`, `KOTLIN` or `GROOVY` | `JAVA` |
| `compatibility` | `NONE`, `THIRD_PARTY_CODEGEN` or `GENERATED_TYPES_CLIENT` | `NONE`; `THIRD_PARTY_CODEGEN` changes the defaults of `modelStyle` (`BEAN`), `resolverReturnType` (`COMPLETION_STAGE`), `environmentParameter` and `throwsException` (`true`) and needs mode `SERVER`; `GENERATED_TYPES_CLIENT` changes the defaults of `clientStyle` (`APOLLO_LEGACY`), `clientPackageLayout` (`SPLIT`), `operationPackages` (`SOURCE`), `unmappedScalars` (`OBJECT`) and `deprecatedRequiredInputs` (`ALLOW`) and needs mode `CLIENT`; an explicit option wins |
| `mode` | `SERVER` or `CLIENT` | `SERVER`; `CLIENT` generates Java only |
| `generateBindingIndex` | `true` or `false` | `false`; server mode only: emits a typed runtime binding index and the expected candidate manifest at `META-INF/micronaut-graphql-tools/binding-index/<resolver-package path>/binding-index.expected`, where the effective resolver package uses `/` in place of `.` |
| `packageName` | string | required (empty, and `validate()` reports it) |
| `modelPackage`, `resolverPackage`, `namesPackage` | string | empty: `<packageName>.model`, `.resolver` and `.names` |
| `generatedAnnotation` | class name, empty for none | `javax.annotation.processing.Generated` |
| `modelStyle` | `RECORD` or `BEAN` | `RECORD`; `BEAN` with `compatibility` `THIRD_PARTY_CODEGEN` |
| `modelFinality` | `FINAL` or `OPEN` | `FINAL`; `OPEN` makes the bean model classes extendable (server mode, `modelStyle` `BEAN`, Java or Kotlin): `non-sealed` for a permitted member of a sealed interface under `sealedAbstractTypes` `AUTO`, `equals` by class, getters final, inputs stay final |
| `beanConstructor` | `NONE` or `ALL_ARGS` | `NONE`; `ALL_ARGS` adds a public all-args constructor, with the properties in schema field order, and an explicit no-arg constructor to a Java or Kotlin bean model; needs `modelStyle` `BEAN`; server mode only |
| `inputStyle` | `RECORD` or `BEAN` | `RECORD`; `BEAN` writes an input as a class with getters and setters (Java) or a data class with `var` properties (Kotlin), independent of `modelStyle`; Groovy inputs are mutable in both; server mode only |
| `referenceDirectory` | a directory, relative to the project | none (off); the plugin checks the generated files against it, file by file, and fails with a unified diff when one differs; `refresh` writes it instead |
| `refresh` | `true` or `false` | `false`; `true` rewrites the reference directory instead of checking it; needs `referenceDirectory` |
| `interfaceTypes` | list of selectors: an SDL object type name, or `@directive` for every object type that applies the directive | empty |
| `interfaceAccessors` | `FOLLOW_MODEL_STYLE`, `FLUENT` or `BEAN` | `FOLLOW_MODEL_STYLE`; the accessor names of an object type that `interfaceTypes` writes as an interface, independent of `modelStyle`: `FLUENT` writes `name()` (Java and Groovy add `@AccessorsStyle(readPrefixes = "")`), so a hand-written record implements it, and `BEAN` writes `getName()`, the names of the `BEAN` model style (a boolean too: `getActive()`). An SDL interface and a union keep following `modelStyle`, so a selected type that implements an SDL interface with fields must have the same style, or the generation fails with `invalid-option-combination`. Kotlin declares properties in every case and ignores the option; server mode only |
| `sealedAbstractTypes` | `AUTO` or `NEVER` | `AUTO`; `NEVER` writes plain interfaces |
| `openInterfaceTypes` | list of SDL interface type names; a named interface is plain (non-sealed), and every other interface and union keeps `sealedAbstractTypes`. With `NEVER` every interface is already plain, so the option changes nothing | empty |
| `inputOmission` | `NONE` or `ARGUMENT_VALUE` | `NONE`; `ARGUMENT_VALUE` writes an `ArgumentValue` component for each selected nullable input field; server mode only |
| `omissionFields` | list of `Type.field` selectors, `*` for either part | empty: every nullable field of every input type; needs `inputOmission` `ARGUMENT_VALUE` |
| `typeNamePrefix`, `typeNameSuffix` | string | empty; around the name of every generated type (object, interface, input, enum and union types, and in client mode the operation types) and of its `<Type>Names` class; resolver contracts keep their template names |
| `nullableAnnotation` | class name, empty for none | `org.jspecify.annotations.Nullable`, in server and client mode; `io.micronaut.core.annotation.Nullable` for `language` `GROOVY` |
| `rootContracts` | `PER_FIELD`, `PER_TYPE` or `NONE` | `PER_FIELD` |
| `contractNameTemplate` | string with `{Field}` and `{Operation}` | `{Field}{Operation}Resolver` |
| `typeContractNameTemplate` | string with `{Type}`, and `{Field}` for `typeContracts` `PER_FIELD` | empty: `{Type}Resolver`, or `{Type}{Field}Resolver` for `PER_FIELD` |
| `kotlinSuspend` | `true` or `false` | `false`; needs `language` `KOTLIN` |
| `subscriptionReturnType` | class name | `org.reactivestreams.Publisher`; `kotlinx.coroutines.flow.Flow` needs `language` `KOTLIN` |
| `resolverReturnType` | `PLAIN`, `COMPLETION_STAGE` or a class name | `PLAIN`; a class is a generic type with one type argument, a `CompletionStage` subtype or a single-value publisher such as `reactor.core.publisher.Mono` |
| `asyncResolverFields` | list of selectors: an SDL type name, `Type.field`, or `@directive` | empty; those methods return `CompletionStage`; needs `resolverReturnType` `PLAIN` |
| `environmentParameter` | `true` or `false` | `false`; `true` adds `graphql.schema.DataFetchingEnvironment` as the last parameter of every method |
| `throwsException` | `true` or `false` | `false`; `true` adds `throws Exception` to every method |
| `optionalForNullable` | `true` or `false` | `false`; `true` returns `Optional` of a nullable type |
| `dataFetcherResultFields` | list of `Type.field` or `Type.field[]` | empty; wraps the value, or each element of a list field with `[]`, in `graphql.execution.DataFetcherResult`, in whichever member the field generates, never both: the model property for a field no resolver method resolves (a type that `interfaceTypes` selects has no such property, so list its field in `resolverFields`), or the contract method for a field in `resolverFields` or with arguments, which leaves the model without the property (mode `SERVER`); to wrap a contract method of a field without arguments, list it in `resolverFields` too |
| `directiveAnnotations` | map from a directive name (without `@`) to an annotation text, with `{{argument}}` placeholders | empty; mode `SERVER`; adds the annotation where the schema applies the directive |
| `contractAnnotations` | list of annotation texts | empty; mode `SERVER`; every generated resolver contract gets them |
| `modelAnnotations` | list of annotation texts | empty; mode `SERVER`; every generated enum, interface, union, record and input type gets them |
| `modelInterfaces` | list of fully qualified interface names | empty; mode `SERVER`; every generated record, bean, Kotlin class and input type implements them besides the interfaces of the schema. A name that resolves on the compile class path or in the JDK must be an interface, or the generation fails with `modelInterfaces: '<name>' is a class, not an interface`; an empty or invalid name fails first, a name listed twice fails, a name of a generated class (a model, an input or an enum type) fails, and a name that does not resolve, such as a marker interface of the module that compiles the generated code, is written as it is and the compiler checks it |
| `typeContracts` | `PER_TYPE`, `PER_FIELD` or `NONE` | `PER_TYPE` |
| `resolverFields` | list of selectors: an SDL type name, `Type.field`, or `@directive` for every field that applies the directive | empty; needs `typeContracts` other than `NONE` |
| `parameterizedFieldResolvers` | `true` or `false` | `true`; `false` leaves a field with arguments to a hand-written resolver |
| `interfaceContracts` | `true` or `false` | `false`; `true` writes the resolver fields of an interface as one contract of the interface |
| `typeMappings` | map from an SDL name or `Type.field` to a class | empty, plus the scalar presets below |
| `typeMappingsFromDependencies` | `true` or `false` | `true`; reads the mappings of the dependency jars the caller gives the generator |
| `scalarWireForms` | map from an SDL scalar name to `STRING`, `NUMBER`, `NUMBER_OR_STRING`, `EPOCH_MILLIS`, `EPOCH_SECONDS` or `UTC_INSTANT` | empty, plus the wire form presets below; client mode only |
| `unmappedScalars` | `ERROR` or `OBJECT` | `ERROR`, `OBJECT` with the preset; client mode only: `OBJECT` makes an unmapped custom scalar `Object` and the error a warning |
| `scalarCompatibility` | `NONE` or `GRAPHQL_JAVA_DATETIME` | `NONE`; client mode only: `GRAPHQL_JAVA_DATETIME` gives a `LocalDateTime` and a `java.util.Date` the wire of graphql-java-datetime (an instant in UTC, `2026-12-24T10:15:30Z`), read from the shapes of a server with `micronaut.graphql.tools.scalars.compatibility=graphql-java-datetime`, and the other date and time classes their ISO text; an entry of `scalarWireForms` or `scalarCodecs` wins for its scalar |
| `scalarCodecs` | map from an SDL scalar name to the class of a `ScalarCodec` subclass | empty; client mode only: replaces the generated wire codec of the scalar |
| `identifierMappings` | map from `Type.name` (an object, interface or input field, or an enum value) or `Type.field.argument` (a field argument) to the generated identifier | empty; mode `SERVER`; generates a member whose name is a keyword of the output language, which keeps its SDL name through `@GraphQLField`; a keyword name without an entry is the error `reserved-name` |
| `dataLoaderParameters` | map from `Type.field` (the SDL names of a root field, or of a field of an object type that has a type resolver method) to `loaderName<Key, Value>` | empty; mode `SERVER`; the contract method of the field gets the parameter `DataLoader<Key, Value> loaderName` after the arguments of the field and before the `DataFetchingEnvironment`. A key or value type is a qualified class name, the name of a schema type (the generated model, or the class that `typeMappings` maps the type or the custom scalar to), or a `java.lang` class such as `Long`. Fields without an entry keep their signature. An entry that names an unknown type or no contract method is `invalid-option-value`; it cannot be combined with `generateBindingIndex`. The runtime binds the parameter at startup by its key and value types, as it binds a hand-written `DataLoader` parameter, and the name only names the parameter: a missing or ambiguous loader fails the startup with `data-loader-not-found` (see the DataLoaders page) |
| `nameConstants` | `NONE`, `TYPES` or `FIELDS` | `FIELDS` |
| `includes`, `excludes` | list of globs | `**/*.graphqls` and `**/*.graphql`; none |
| `commentsAsDescriptions` | `true` or `false` | `false`. The runtime serves `#` comment lines before a definition as its description unless `micronaut.graphql.tools.schema.comment-descriptions` is `none`; set `true` so that generated docs carry the comments as that key's default `raw` reads them (not trimmed) |
| `schemaMaxTokens` | a positive integer | none: the limit of graphql-java's SDL parser, which is the largest `int`, so no file is refused; the most tokens of one schema file, set to bound the size of a schema that comes from outside. A file over the limit is a `schema-syntax-error` that names the option, and a value that is not positive is an `invalid-option-value` error. Set it to the value of `micronaut.graphql.tools.schema.max-tokens` |
| `warningsAsErrors` | `true` or `false` | `false`; `true` makes every warning an error: the generation fails with the warning as an error and writes no file. It applies to every warning of the diagnostics table (the `unused-*` entries, `unenforced-input-guard`, `name-collision` when it is a warning, `unmapped-scalar-object`, and `deprecated-required-input` under `ALLOW`), in server and client mode |
| `operationIncludes`, `operationExcludes` | list of globs | `**/*.graphql`; none. Client mode only: the operation documents of a directory |
| `generateInterface` | `true` or `false` | `false`; client mode only: also writes a `@GraphQLClient` interface with one method for each query and mutation, in `packageName`; a subscription has no method (the declarative client does not run subscriptions yet) and gets the warning `subscription-not-in-interface`, while its request class and result types are still generated |
| `generateClientClass` | `true` or `false` | `false`; client mode only: also writes a plain class, `<clientInterface>Operations` or `clientClass`, in `packageName`, whose constructor takes a `GraphQLHttpClient` and whose methods are the methods of the generated interface (a blocking method that returns the payload, and the same name with the suffix `Async` that returns a `CompletableFuture` of it), each sending the generated request class with that client, so the client is chosen at run time; it needs no interface, and a subscription has no method and gets the warning `subscription-not-in-interface`, as for the interface |
| `clientClass` | simple Java name | empty: `<clientInterface>Operations`, which is `ClientOperations` unless the interface is named; needs `generateClientClass` |
| `clientStyle` | `DEFAULT` or `APOLLO_LEGACY` | `DEFAULT`, `APOLLO_LEGACY` with the preset `GENERATED_TYPES_CLIENT` of `compatibility`; client mode only: `APOLLO_LEGACY` names the request classes `<Operation>Query`, `<Operation>Mutation` or `<Operation>Subscription` and nests `Variables`, `Data` and the result types in them (see below); read in any case |
| `clientPackageLayout` | `FLAT` or `SPLIT` | `FLAT`, `SPLIT` with the preset; `clientStyle` `APOLLO_LEGACY` only: `SPLIT` keeps the request classes in `modelPackage` and writes the inputs, the enums and the scalar codecs to `typePackage` and the fragments to `fragmentPackage` (see the package layout of the legacy style) |
| `operationPackages` | `MODEL` or `SOURCE` | `MODEL`, `SOURCE` with the preset; `clientStyle` `APOLLO_LEGACY` only: `SOURCE` writes a request class to `modelPackage` and the dotted directory of its document, relative to its operation directory |
| `typePackage`, `fragmentPackage` | package names | `<modelPackage>.type` and `<modelPackage>.fragment`; `clientPackageLayout` `SPLIT` only |
| `clientInterface` | simple Java name | `Client` |
| `clientId`, `clientSchema` | string | empty: the `id` and `schema` members of `@GraphQLClient` are left out |
| `duplicateTypes` | `ERROR` or `MERGE` | `ERROR`; `MERGE` merges identical definitions of one type across schema files, and a definition that differs is still an error naming both files |
| `duplicateOperations` | `ERROR` or `DEDUPLICATE` | `ERROR`; client mode only: `DEDUPLICATE` drops identical definitions of one operation or fragment across documents, and one that differs is still an error naming both files |
| `deprecatedRequiredInputs` | `ERROR` or `ALLOW` | `ERROR`, `ALLOW` with the preset; client mode only: `ALLOW` passes a deprecated required input field or argument with a `deprecated-required-input` warning that names it |

An unmapped custom scalar is a diagnostic: there is no silent fallback to `String`. Client mode alone has the explicit choice `unmappedScalars` `OBJECT` (below).

## Keyword names

A field, an input field, a field argument or an enum value of the server models whose name is a keyword of the output language (`case`, `default`, `class`, `package`) fails the generation with `reserved-name`, and the message names the option that fixes it. `identifierMappings` maps `Type.name` to the identifier the generated code uses, for a field of an object, interface or input type and for an enum value, and `Type.field.argument` for a field argument:

```
identifierMappings.Rule.case=caseValue
identifierMappings.Rule.default=defaultValue
identifierMappings.Kind.class=CLASS
identifierMappings.RuleInput.case=caseValue
identifierMappings.Query.lookup.default=defaultValue
```

A Kotlin enum class already has the members `name`, `ordinal` and `entries`, so in Kotlin a value of one of these names is `reserved-name` too and takes an entry in the same way. The same holds in Groovy for a value named `MIN_VALUE`, `MAX_VALUE` or `metaClass`, which a Groovy enum does not have room for, and for a field of a model, input or interface whose Groovy property is `metaClass`, which every Groovy class has already.

A client has no option that renames a value: in mode `CLIENT` a value that is a Java keyword or a reserved literal gets a trailing underscore (`public` is the constant `public_`, with another underscore while a value of the enum has that name), and the constant keeps the name of the schema on the wire, also as `rawValue()` in the style `APOLLO_LEGACY`.

The member keeps its SDL name: the generator writes `@GraphQLField("case")` on the record component, the bean field, the Kotlin or Groovy property, the interface accessor and the enum constant, and the runtime binds the schema field or value to the member with that annotation. An input field is bound the same way on the component or property of the input class, and an argument through `@GraphQLArgument("default")` on the parameter of the contract method. A bean accessor takes the identifier, so `Rule.case` mapped to `caseValue` gives `getCaseValue` and `setCaseValue`; map it to `case_` or any other name to choose the accessor. A field of an interface needs the same entry on each implementing type, because every type has its own entries.

* An entry whose value is a Java keyword or is not a Java identifier is `invalid-option-value`; a Kotlin or Groovy keyword is `reserved-name` for that language. Both name the entry.
* Two members of one type that get the same identifier are the error `name-collision` naming both.
* An entry may rename a name that is not a keyword.
* Two input fields of one type, or two arguments of one field, with the same identifier are the error `name-collision` too. The option needs `mode` `SERVER`.

## Type mappings

A `typeMappings` key is the SDL name of a scalar, or of an object, enum or input type (the class is an existing one and nothing
is generated for the type), or `Type.field` for a field whose type is a scalar (it replaces the named type of that field inside
any list). A `Type.field` key for a field of another kind is the error `field-mapping-not-scalar`: a GraphQL type has one Java
type, so map the type itself. An object type that is mapped and is a member of a union, or implements an interface, cannot be
generated as a permitted subtype: the union or interface is then a plain interface and the generator reports the warning
`mapped-member`; the application registers the class as a member itself. A union member or interface implementer that is a root
operation type has no generated model either, so `root-operation-member` reports that the relation is omitted; add the generated
interface to the root class yourself when it should be a runtime member.

A scalar that the library registers at runtime has a preset, so a schema that declares it needs no entry, and the class matches the
runtime `GraphQLScalarMapping`. A preset applies to a scalar only, and an entry of `typeMappings` wins over it. The scalars module
and the generator are checked against each other, so the table follows `StandardScalar`.

| Scalar | Class |
| --- | --- |
| `Long`, `Short` | `java.lang.Long`, `java.lang.Short` |
| `BigDecimal`, `BigInteger` | `java.math.BigDecimal`, `java.math.BigInteger` |
| `JSON` | `java.lang.Object` |
| `Upload` | `io.micronaut.http.multipart.CompletedFileUpload` |
| `Instant`, `LocalDate`, `LocalTime`, `LocalDateTime`, `OffsetTime`, `OffsetDateTime`, `ZonedDateTime`, `YearMonth`, `Year`, `Duration`, `Period` | the `java.time` class of the same name |
| `Url`, `UUID`, `Locale`, `Currency` | `java.net.URL`, `java.util.UUID`, `java.util.Locale`, `java.util.Currency` |
| `PositiveInt`, `NegativeInt`, `NonPositiveInt`, `NonNegativeInt` | `java.lang.Integer` |
| `PositiveFloat`, `NegativeFloat`, `NonPositiveFloat`, `NonNegativeFloat` | `java.lang.Double` |

`ScalarPresets.presets()` returns the table. Any other custom scalar needs an entry; the error names it.

**Wire forms of a client.** In client mode the class of a custom scalar is also read and written in a JSON form that
`scalarWireForms` names for the scalar, so a client can map one scalar to another class or form than another client of the same
schema does (each client is one generation with its own options and its own package). A scalar that has a wire form gets a codec
class `<Scalar>Wire` in the model package, a singleton that extends `ScalarCodec` of the client module, and the record components of the
scalar name it as their serializer and deserializer, for a value, a list of values and a variable or input field that may be left out.
Reading accepts the other JSON token of the form (a string for a number, a number for a string).

| Class | Forms | Preset |
| --- | --- | --- |
| `java.lang.Long` | `STRING`, `NUMBER`, `NUMBER_OR_STRING` | `NUMBER_OR_STRING`: a number up to 2^53 - 1 in magnitude, a string beyond it, so a JavaScript client does not round it |
| `java.math.BigDecimal` | `STRING`, `NUMBER` | `STRING` |
| `java.math.BigInteger` | `STRING`, `NUMBER`, `NUMBER_OR_STRING` | `STRING` |
| `java.time.YearMonth` | `STRING` | `STRING` (Micronaut Serialization has no form of its own for it) |
| `java.time.Year` | `STRING`, `NUMBER` | none |
| `java.time.Instant`, `java.time.Duration` | `STRING`, `EPOCH_MILLIS`, `EPOCH_SECONDS` | none |
| `java.time.OffsetDateTime`, `ZonedDateTime`, `LocalDateTime`, `LocalDate`, `LocalTime`, `OffsetTime` | `STRING` (ISO-8601) | none |

Generated codecs for `BigDecimal` and `BigInteger` reject decoded value text with more than 512 decimal digits before constructing the mapped value.
The text count includes fractional and exponent digits of a `BigDecimal`; signs, the decimal point and the exponent marker do not count. A parsed
`BigDecimal` and its default `STRING` output must also expand to at most 512 plain decimal digits, including a leading zero. The output check runs
before `toPlainString()` expands the value, so a compact exponent can pass the text limit but fail the expanded-value limit. The limit check throws a
Serde exception that names the mapped class; the generated request encoder wraps an encoding failure in `GraphQLClientException`.

A class without a preset keeps the form of Micronaut Serialization until `scalarWireForms` names one. The presets are the form
that `ScalarWireForm.presetOf(className)` returns, and an entry of `scalarWireForms` replaces the preset of its scalar. An entry that
names a form that the class of the scalar does not support is the error `client-scalar-conflict`, which names the option; an entry for
a scalar that no operation reaches is the warning `unused-scalar-wire-form`, and an entry in server mode is an invalid option combination.

A date-time form (`STRING` of `OffsetDateTime`, `ZonedDateTime`, `LocalDateTime` or `Instant`) reads an ISO local date-time such as
`2020-01-02T03:04:05` (as UTC), an offset date-time such as `2020-01-02T03:04:05+02:00` and an instant such as `2020-01-02T01:04:05Z`, and
normalises the value to the mapped class (`LocalDateTime` and `Instant` hold the UTC time of an offset value). Writing stays strict: the ISO
text of the class. A value of no form fails with the Micronaut Serialization error that names the class and the text.

**Unmapped scalars and codec classes of a client.** With `unmappedScalars` `OBJECT` a custom scalar that no mapping gives a class is
`java.lang.Object` in the generated Java, the `unmapped-scalar` error becomes the warning `unmapped-scalar-object` that names the scalar, and
its value is whatever Micronaut Serialization reads for the JSON token (a string, a number, a boolean, a list or a map), never a Jackson tree
type. An entry of `scalarCodecs` names a public, non-final `ScalarCodec` subclass with a public constructor without parameters. The generated
`<Scalar>Wire` class then extends it, as a singleton bean (so the class needs no annotation of its own and no reflection), and the record components
of the scalar use it for read and write instead of a wire form; it wins over `scalarWireForms`, and the scalar still needs its class in `typeMappings`. The generator checks the class when the dependencies it is given hold it: a class that is not a `ScalarCodec`, or
has no public constructor without parameters, is the error `invalid-scalar-codec` that names the option. A class of the module being built
is checked by the compiler, which rejects a final class. Both options apply to every style and leave the output unchanged by default.

**Mappings between modules.** The generator writes `META-INF/micronaut-graphql-tools/type-mappings.properties` for its own output:
one `SdlName=qualified.ClassName` line for each type it generates and each custom scalar it maps, sorted by name, with no date, so
the bytes only change when the mappings do (`GraphQLCodeGenerator.generate()` returns it as a `GeneratedFile`; a build plugin puts it
in a resource directory; both plugins do). A module that depends on it passes the dependency jars or class directories (`withDependencies`, or the
`dependencies` argument of `IrBuilder`; the plugins pass the compile classpath), and with `typeMappingsFromDependencies` on the generator reads that file from each of
them. The order of precedence is the `typeMappings` option, then the dependencies, then the presets. The jars are read in the order of
their paths and the first mapping of a name wins; two jars that map a name to different classes, an unreadable jar and a value that is
no class name are the warning `dependency-type-mappings`.

**Version stamp.** Every successful `generate()` also returns `META-INF/micronaut-graphql-tools/codegen.properties` (`CodegenVersionFile`),
a resource with the line `version=<version of the generator>`; the generator takes the version from a resource that its build writes. The
client reads it at startup and compares it with its own version (`micronaut.graphql.tools.client.version-check`). A second line,
`packages=<a,b>`, lists the packages of the generated types that a mapper of Micronaut Serialization has to know: the models, inputs, enums
and abstract types, and in client mode the scalar codecs and the variables records of the operations (`StampedPackages`). It leaves out
the packages that hold only other output (the resolver contracts, the name constants, the request classes, the client interface); a
client built without a mapper reads it. The list is sorted, has no repeats and is left out when empty, and a stamp of an older generator
has none. `GeneratedFile.isResource()` tells a build plugin to write a file under its resource root; both plugins use it, so neither has
a writer of its own.

The string form of a list is `name.size` followed by `name.0`, `name.1` and so on (an empty list is `name.size=0`); the
string form of a map is `name.<key>`, for example `typeMappings.Date=java.time.LocalDate`. An absent key has its default.
`fromMap` reports an unknown key, an invalid enum constant (the message lists the valid ones), a number or a boolean that does
not parse, and an incomplete list, each as a diagnostic that names the option. `validate()` reports an invalid name, an empty
`includes`, `kotlinSuspend` or a `kotlinx.coroutines.flow.Flow` `subscriptionReturnType` with a language other than Kotlin, and client mode with a language other than Java.

## Schema loader and IR

The IR is the only thing that the emitters see. It is a tree of immutable records, language neutral, and a pure function of the schema
files and the options.

**Loading.** With `fromDirectory`, the files are those under the directory whose path relative to it matches a glob of `includes`
(default `**/*.graphqls` and `**/*.graphql`) and no glob of `excludes`. A glob matches the relative path with `/` separators on every
platform: `*` stops at `/`, `**` does not, `**/` also matches no directory (so `**/*.graphqls` matches a file in the root), `?` is one
character and `{a,b}` is an alternative. The files are sorted by the UTF-8 bytes of their relative path and a path that appears twice is read
once, so the order of the directory listing, or of the files that a caller passes, changes nothing. Definitions keep their order
inside a file. Every `extend` is merged after the base definitions of all files, in file order, so an extension may come before its
base. A file that holds only operations or fragments (client documents) or only comments is skipped and listed in `skippedFiles`; it is
not an error. A schema without a `schema` block has the roots `Query`, `Mutation` and `Subscription` when it defines `Query`, as the
runtime and the compile-time checks decide. This loader does not call the runtime code, because the module depends on no other
module of the library, so a change to those rules is made in both places.

**Nodes.** `ModelType`, `InputType`, `EnumType`, `AbstractType` (an interface, a union, or an object type that `interfaceTypes`
selects), `ScalarType`, `ResolverContract` (`ContractMethod`, `Argument`, `Wrapper`) and the name classes (`NameClass`, with its `NameConstant`s). Each carries the SDL name and the generated
name side by side (`Names`), `Docs` (description and deprecation), the applied directives as a name and string arguments (including
`@deprecated` when `directiveAnnotations.deprecated` is configured) and an `Origin` (relative path, line, column) that is never written into generated code. Every type
reference (`TypeRef`) keeps its nullability exactly; primitive or boxed is a rule of the emitter, except that a `Field` has a `boxed` flag (below). A reference is a `Builtin`, a `Mapped` external class
(`typeMappings`, by SDL name or by `Type.field`, which replaces the named type of that field inside any list), a `Reference` to a generated
type, or a `ListOf`. An interface that implements an interface keeps it in `implemented`. A sealed interface lists its `members`
(the object types and interfaces that implement it, or the members of a union) and is open when it has no member, when a member is
mapped to an external class, when a union has a member that `interfaceTypes` selects, or when `sealedAbstractTypes` is `NEVER`. A model lists the unions it belongs to in `memberOf`.
A field that implements an interface field follows these rules, so that the generated types compile: a list whose element type the
implementation narrows (`[Node!]!` in the interface, `[Folder!]!` in the object) keeps the element type of the interface in the IR,
because Java generics are invariant and the generator writes no wildcards, and the diagnostic `narrowed-list-field` says so; a non-null
`Int`, `Float` or `Boolean` that implements a nullable one has `boxed` set, because a primitive return cannot override a boxed one. A single
narrowed value (`Node` in the interface, `Folder` in the object) is left alone, because a Java accessor may return a subtype. An implementing
field with arguments cannot provide the no-argument accessor generated for an interface field without arguments, so generation reports
`interface-field-conflict`. A `typeMappings.Type.field` entry that makes the implementing field incompatible with the interface field's Java
type reports the same error and names the mapping option. The root types are not models: each field of
`Query`, `Mutation` and `Subscription` is a `ResolverContract` named by `contractNameTemplate` in `resolverPackage`, extending
`QueryResolver`, `MutationResolver` or `SubscriptionResolver`. With `kotlinSuspend` a query or mutation method has the wrapper `SUSPEND`;
a subscription method is wrapped in `subscriptionReturnType`. `rootContracts` `PER_TYPE` groups the fields of a root type into one contract named by the type and `Contract`, and `NONE` generates none; the fields of the root types are still validated. An `extend schema` block without a `schema` block adds its operations to the implicit roots (`Query`, `Mutation`, `Subscription`) that the files define. Every list is in schema order.

**Return and parameter options.** By default a query, mutation or type contract method returns the value itself and takes only the
field arguments (and the source object of a type contract), so a service allocates no future per field. `resolverReturnType`
`COMPLETION_STAGE` wraps every such return in `CompletionStage<T>`; a class name wraps it in that generic class (for example
`reactor.core.publisher.Mono`, which the binding adapts as a single value); `asyncResolverFields` makes only the selected fields return a
`CompletionStage` while the rest stay plain. A subscription method always returns `subscriptionReturnType`, and the options below that
change a return do not apply to it. `optionalForNullable` returns `Optional<T>` for a nullable field type (the binding reads an empty
`Optional` as `null`); `dataFetcherResultFields` returns `DataFetcherResult<T>` for `Type.field`, and `List<DataFetcherResult<E>>` for
`Type.field[]` on a list field. An entry also selects the property of a generated object type (a model property, not a method of a contract): `Type.field` makes the property `DataFetcherResult<T>` and `Type.field[]` makes a list property `List<DataFetcherResult<E>>`, in Java records and beans, Kotlin data classes and Groovy classes alike, and graphql-java unwraps each value and keeps its errors and local context. The target is an error when it cannot carry the wrapper (a subscription field, an accessor of an interface, a property that an implemented interface declares too, a property of an object type that `interfaceTypes` selects, a field of a type that is not generated, and any `CLIENT` model: the option with mode `CLIENT` is the error `invalid-option-combination`). The wrappers nest in the order the binding accepts: `CompletionStage`, then `DataFetcherResult`, then `Optional`.
`environmentParameter` adds `DataFetchingEnvironment` as the last parameter (named `environment`, with leading underscores when an argument
has that name) and `throwsException` declares `throws Exception`. `resolverReturnType` other than `PLAIN` and `asyncResolverFields` cannot
be combined with `kotlinSuspend`. An invalid `resolverReturnType` is `invalid-option-value`; `Type.field[]` on a field that is not a list is
`invalid-option-value` with a location. The classes are not looked up: whether a class is a `CompletionStage` subtype is checked by the
binding when the application is compiled and started.

**Annotation options.** An annotation text is a qualified class name with optional members in Java syntax: `com.example.Secured("{{role}}")`,
`@com.example.Limit(max = 10, names = {"a", "b"})`. A member without a name is `value`; the leading `@` is optional. Only the syntax is checked
(a qualified name, balanced brackets, a value for every member), so a text that is not well formed is `invalid-option-value` on the entry, and
the class is not looked up: the generated code compiles when the class is on the classpath of the project. `directiveAnnotations` maps a
directive to one annotation and puts it on what carries the directive in the schema: the contract method of a field, the generated type of a
type definition (an object, interface, union, enum or input type), and the record component or accessor of a field of a model. In Kotlin the annotation of a field of a data class, an interface or a bean is placed on the property with the `get:` target, and the mapped annotations of the same-named field of every implemented interface are placed on it too (the nearest declaration wins per annotation type; siblings at one level keep their values, so differing values of a non-repeatable annotation fail at compile time). The built-in `deprecated` mapping stays on the constructor parameter of a data class, and the fields of an input type take the same `get:` placement. A Kotlin interface leaves out a field that it only repeats from an interface it implements, even when the repeat has a description or a deprecation (the implementing property keeps its own), because a third declaration of one property makes the introspection of the implementing class fail to load. A Groovy class writes the annotation on an explicit getter of the property, and the property of an object type that implements an interface also gets the annotation that a directive on the same-named interface field maps to (an interface that the interface implements counts too). In its text,
`{{argument}}` is the value of the argument of that use of the directive: written as it is, except inside a string literal of the annotation
where it is escaped for the literal. A string argument is its content, any other value is written in GraphQL syntax (`3`, `RED`, `[1, 2]`). A
placeholder that names no argument at a use of the directive, including an optional argument that the use leaves out, is the error
`unknown-annotation-placeholder` with the schema location, and a directive that no annotated element applies is the warning
`unused-directive-annotation`. For the built-in `deprecated` directive, the mapping also annotates enum values and emitted resolver
parameters; `{{reason}}` uses the explicit non-null reason or `No longer supported` when omitted or null. `contractAnnotations` and `modelAnnotations`
take texts without placeholders. The three options need mode `SERVER`. No template can change the shape of the generated code.

**Type contracts.** A field that is not a record component because it has arguments (`parameterizedFieldResolvers`), or because `resolverFields`
selects it, is a method of a type contract: a `ResolverContract` with no operation, extending `TypeResolver<T>` where `T` is the generated class of
the type (the `source` of the contract). The method has the name of the field, the source object as its first parameter (named `source`, or
`_source` and so on when an argument has that name), then the arguments in schema order. An argument with a default value is nullable.
`typeContracts` `PER_TYPE` writes one contract for each type, named `{Type}Resolver` (by default; `typeContractNameTemplate` changes it) with the SDL name of the type in `resolverPackage`, and
`PER_FIELD` one for each field, named `{Type}{Field}Resolver`; `NONE` writes none and leaves the fields with arguments out of the model. A
resolver field without arguments is removed from the record, so the contract binds with strict `precedence`. Only generated object types and
interface types have contracts; a type that `typeMappings` maps to a class of your own has none. With `interfaceContracts` an interface that
declares a resolver field gets the contract, and the types that implement the interface leave the field to it; by default an interface has none. Without `interfaceContracts` the interface keeps its accessor, so a type that implements it keeps the
record component for a field that `resolverFields` selects and the interface also declares without arguments. An object type that
`interfaceTypes` selects keeps its `@Introspected` annotation even when every field moves into a contract. The selection of such a field is therefore not a contract: it becomes a model property that the runtime reads like any other, so a resolver bean method for it, and any security annotation on that method, is not used; set `interfaceContracts` to `true` or give the field an argument to resolve it in a contract. An interface that `typeMappings` maps to an own class is not generated and adds no accessor, so it does not change this.
A bean can implement several contracts of one type, but a Java class cannot implement the contracts of two types, because `TypeResolver<T>`
cannot be inherited with different arguments.

**Documentation.** The description is the SDL description, or with `commentsAsDescriptions` the `#` comment lines before a definition
(a line that holds only `#` ends them), as graphql-java reads them. The runtime serves those comments as descriptions unless `micronaut.graphql.tools.schema.comment-descriptions` is `none`, so set `commentsAsDescriptions` to `true` for the generated docs to carry the same text as introspection serves with the default `raw`. Neither JavaPoet nor KotlinPoet escapes comment text, so the loader
escapes it once for every emitter: `*/` and `/*` (Kotlin nests comments), a backslash (a `\u` sequence is read inside comments), `<`, `&` and `@`
become character references such as `&#47;`, and line endings become `\n`.

**Diagnostics.** Every problem is a `Diagnostic` with a stable code, a message that names the schema element and its location
(`path:line:column`), and the origin; one run reports all of them, in a stable order that does not depend on the order of the files given. When a diagnostic is an error the IR is empty.

With `warningsAsErrors` `true` every warning in the table below is promoted to an error at the end of the run, with the same code and message: the Gradle and Maven plugins fail the build, and the generator returns no file. A run without a warning is unchanged.

| Code | Severity | When |
| --- | --- | --- |
| `schema-file-unreadable` | error | A schema file or directory does not exist or cannot be read |
| `no-schema-files` | error | No file under the directory matches `includes` and `excludes` |
| `operation-file-unreadable` | error | Client mode: an operation document or directory does not exist or cannot be read |
| `operation-syntax-error` | error | Client mode: an operation document is not valid GraphQL |
| `no-operation-documents` | error | Client mode: no document is given, none matches `operationIncludes` and `operationExcludes`, or the documents define no operation |
| `duplicate-operation` | error | Client mode: two operations have one name; the message names both places |
| `anonymous-operation` | error | Client mode: an operation has no name, which names its request class |
| `duplicate-fragment` | error | Client mode: two fragments have one name |
| `operation-invalid` | error | Client mode: the assembled document is not valid against the schema (graphql-java validation, the same as the compile-time checks), or the operation spreads a fragment that no document defines |
| `client-schema-invalid` | error | Client mode: the schema cannot be built to validate the operations |
| `reserved-typename-alias` | error | Client mode: a field is aliased to `__typename`, which the injection of the type name reserves |
| `document-too-large` | error | Client mode: the assembled document is longer than a string constant of a class file (65,535 bytes) |
| `subscription-not-in-interface` | warning | Client mode with `generateInterface` or `generateClientClass`: a subscription operation has no method in the generated interface or class, because neither the declarative client nor a call of `GraphQLHttpClient` runs it; its request class and result types are still generated |
| `fragment-interface-skipped` | warning | Client mode: a result model keeps the fields of a fragment it spreads but does not implement the fragment's interface (see below) |
| `schema-syntax-error` | error | A file is not valid GraphQL |
| `duplicate-definition` | error | A type, field, argument, enum value or root operation is defined twice; the message names both places |
| `extension-without-base` | error | An `extend` names a type that no file defines |
| `extension-kind-mismatch` | error | An `extend` is of another kind than its base, such as `extend type` of an enum |
| `unknown-type` | error | A field, argument, union, interface or root operation names a type that is defined nowhere and not in `typeMappings` |
| `unmapped-scalar` | error | A custom scalar has no `typeMappings` entry; there is no silent `String` |
| `reserved-name` | error | A type, field, argument or enum value name (server mode) is a Java keyword, a Kotlin enum value is named `name`, `ordinal` or `entries`, a Groovy enum value is named `MIN_VALUE`, `MAX_VALUE` or `metaClass`, a field of a Groovy model, input or interface has the property `metaClass`, or an `identifierMappings` value is (and a Kotlin or Groovy keyword for that language); a generated type or contract name is `record`, `var`, `sealed`, `permits` or `yield`, which Java restricts as type names in every output language |
| `invalid-implements` | error | A type implements a type that is not an interface, such as an object type or an enum |
| `invalid-union-member` | error | A union has a member that is not an object type |
| `reserved-contract-name` | error | `contractNameTemplate` resolves a contract to `Query`, `Mutation` or `Subscription`, the name of a root type |
| `object-method-name` | error | A field or (client mode) variable is named like a method of `java.lang.Object` (`clone`, `finalize`, `getClass`, `hashCode`, `notify`, `notifyAll`, `toString`, `wait`), or a field of a Java `BEAN` model or input has the accessor `getClass`, as `Class` does |
| `name-collision` | error, or warning | Two schema elements, or an element and a generated helper class (`GraphQLTypeNames`, `<Type>Names`), generate the same class, or two name constants of one class have the same identifier, or two members of one type get the same identifier through `identifierMappings`, or two fields of a type with JVM accessors (a Java `BEAN` model, interface or input, any Kotlin type; Groovy is not checked) get the same accessor (`name` and `Name`; Kotlin accepts one name with two JVM types); the class comparison folds the case of the path, because two names such as `Foo` and `foo` overwrite each other on a case-insensitive file system. A warning when a generated type has the simple name of a `java.lang` class that the emitted source uses unqualified (such as `Integer`, `Double`, `Boolean` or a mapped wrapper like `Long`): the source is unchanged, and references to that platform type in the package resolve to the generated type |
| `root-type-reference` | error | A field or argument has a root operation type as its type (map it with `typeMappings`) |
| `field-mapping-not-scalar` | error | A `Type.field` entry of `typeMappings` names a field whose type is an object, interface, union, enum or input type |
| `mapped-member` | warning | A union has a member, or an interface an implementing type, that `typeMappings` maps to an external class; the union or interface is not sealed (reported with `sealedAbstractTypes` `AUTO` only) |
| `mapped-interface-directive` | warning | A field of an interface that `typeMappings` maps to an external class has a directive that `directiveAnnotations` maps to an annotation; the generator does not emit the interface, so declare the annotation on the mapped class |
| `conflicting-directive-annotations` | error | In Groovy output, a model field gets two annotations of one mapped directive with different values, from its own field and the fields of the interfaces it implements; the getter would carry a duplicate annotation; reported only for an annotation class that the dependencies hold and that is not `@Repeatable` |
| `root-operation-member` | warning | A union member or interface implementer is a root operation type, which has no generated model; the relation is omitted |
| `selected-member` | warning | A union has a member that `interfaceTypes` generates as an interface; an interface cannot implement the union, so the union is not sealed |
| `narrowed-list-field` | warning | A field implements an interface field of a list type with a narrower element type; the generated type keeps the element type of the interface, because Java generics are invariant |
| `interface-field-conflict` | error | An implementing field has arguments while an interface field generates a no-argument accessor, a field mapping conflicts with the interface field's Java type, or implemented interfaces require incompatible Java field types |
| `dependency-type-mappings` | warning | The mappings of a dependency conflict with another's, are unreadable or are not class names |
| `unused-type-mapping` | warning | A `typeMappings` entry names no type or field of the schema |
| `invalid-operation-package` | error | Client mode with `operationPackages` `SOURCE`: the directory of an operation document has a segment that is not a Java package name, such as a keyword or a name with a hyphen; the message names the document and the segment |
| `client-name-collision` | error | Client mode: two field names of a result model, input type or fragment interface, or two variables of an operation, become the same Java name after the identifier rules, such as `Class` and `class` or `OrderId` and `orderId`; with `clientStyle` `APOLLO_LEGACY` also a request class that has the name of a schema type or of another request class, or an input type or enum type named `Builder`; with `APOLLO_LEGACY` also an input field or variable that may be left out (nullable, or with a default value) and whose name plus `Input` or plus `IfNotNull` is the name of a sibling, because both generate the builder setter of that name; an input record that has a field named `builder` gets no builder and is not checked |
| `client-scalar-conflict` | error | Client mode: the class of a custom scalar does not support the wire form that `scalarWireForms` names for it |
| `unused-scalar-wire-form` | warning | Client mode: a `scalarWireForms` entry names no custom scalar that an operation reaches |
| `unmapped-scalar-object` | warning | Client mode with `unmappedScalars` `OBJECT`: a custom scalar has no class, so it is `Object` |
| `invalid-scalar-codec` | error | Client mode: a `scalarCodecs` class is not a public, non-final `ScalarCodec` subclass or has no public constructor without parameters |
| `unused-interface-type` | warning | An `interfaceTypes` entry names no object type of the schema, or names a directive that no object type applies; an `openInterfaceTypes` entry names no interface type of the schema |
| `unused-resolver-field` | warning | A `resolverFields` entry matches no field of a generated object or interface type |
| `unused-async-resolver-field` | warning | An `asyncResolverFields` entry matches no method of a resolver contract |
| `unused-data-fetcher-result-field` | warning | A `dataFetcherResultFields` entry selects no field of the schema; an entry that selects a field that cannot carry the wrapper is the error `invalid-option-value` |
| `unknown-annotation-placeholder` | error | A `directiveAnnotations` placeholder names no argument of the directive where the schema applies it |
| `unused-directive-annotation` | warning | A `directiveAnnotations` entry names a directive that no annotated element of the schema applies |
| `unenforced-input-guard` | warning | A `directiveAnnotations` entry maps a directive to a security annotation (`io.micronaut.security.annotation.Secured`, or `RolesAllowed`, `PermitAll` or `DenyAll` of `jakarta.annotation.security` or `javax.annotation.security`) and the schema applies the directive to an input field; input fields are not guarded at runtime, so the message names the input type, the field and the directive; a custom or other guard annotation is not recognised, so no warning is reported for it either |
| `unenforced-type-guard` | warning | A `directiveAnnotations` entry maps a directive to a security annotation (`io.micronaut.security.annotation.Secured`, or `RolesAllowed`, `PermitAll` or `DenyAll` of `jakarta.annotation.security` or `javax.annotation.security`) and the schema applies the directive to an object type (including one that `interfaceTypes` binds); the annotation goes on the generated class only, so the fields of the type are not guarded, and the message names the object type and the directive; a custom or other guard annotation is not recognised, so no warning is reported for it either |
| `unused-omission-field` | warning | An `omissionFields` entry selects no nullable field of an input type |
| `input-too-wide` | error | An input type exceeds the JVM width for its generated form. Java records and Groovy classes allow 254 constructor slots; Kotlin server input data classes allow 255 `copy$default` slots, including one mask per 32 fields plus receiver and marker. Non-null `Float` and mapped `Long` or `Double` take two slots in Kotlin; nullable values, lists and omission wrappers take one |
| `model-too-wide` | error | An object type exceeds the JVM width for its generated form. Java records and Groovy classes allow 254 constructor slots; Kotlin data classes (`modelStyle` `RECORD`) allow 255 `copy$default` slots, including one mask per 32 model components plus receiver and marker. Non-null Kotlin `Float` and mapped `Long` or `Double` take two slots; nullable values and lists take one. A Java or Kotlin bean is not measured, except with `beanConstructor` `ALL_ARGS`: it then has a constructor, and Java measures it like a record (254 slots) and Kotlin counts the parameter slots of its secondary constructor against the same limit, with no `copy$default` method |

The option diagnostics (`unknown-option`, `invalid-option-value`, `missing-option`, `invalid-option-combination`) are described under the
options above. In server mode a keyword or `Object` method name is an error unless `identifierMappings` renames it (see Keyword names). In client mode the
identifier rules below apply to every name; a name that is an `Object` method after the rules is the error `object-method-name`.

**Models.** With `GROOVY` the models are classes with properties, read-only for `RECORD` and mutable for `BEAN`, and the inputs are classes with writable properties; an interface declares getters. With `modelStyle` `RECORD` (the default), the Java emitter writes one record for each object type that is not a root type and
that `interfaceTypes` does not select, in `modelPackage`. The record has `@Generated` (no date), `@Introspected`, the description as Javadoc
and `@Deprecated` for a deprecated type or field, and `@GraphQLType(name = "<SDL name>")` when a prefix or suffix makes the generated name
differ from the SDL name. It carries no serialization annotation: the library reads a server model through its introspection.

The generator writes no type dictionary and no index of the generated contracts. The annotation is what binds a union member or an interface implementation whose name was changed, and the compile-time checks see the generated sources as ordinary sources.

| Rule | Result |
| --- | --- |
| Components | The fields in schema order, the fields of an extension after those of the base definition. A field with arguments, or one that `resolverFields` selects, is not a component: a type contract resolves it |
| `ID`, `String` | `String` |
| `Int`, `Float`, `Boolean` | `int`, `double`, `boolean` for a non-null value in a component; `Integer`, `Double`, `Boolean` for a nullable one, and for a non-null field with `boxed` set (it implements a nullable interface field) |
| A list | `java.util.List` of its element, with no wildcard; the elements are always reference types; no `Set` and no array |
| A nullable position | The `nullableAnnotation` as a type annotation on the component and on each nullable list element (`@Nullable List<@Nullable String>`); a primitive is never annotated. An empty `nullableAnnotation` writes none |
| An enum, input, model or interface | The generated class |
| A mapped type or scalar | The class of `typeMappings` |
| Interfaces and unions | `implements` lists the interfaces of `implemented`, then the unions of `memberOf` |
| Docs | The description is the Javadoc of the record; a component with a description or a deprecation gets a `@param` line (a record component has no Javadoc of its own), and a deprecation reads `Deprecated: <reason>` |
| JSpecify | When `nullableAnnotation` is in `org.jspecify.annotations`, the `package-info.java` of the model package is `@NullMarked`, except a package that holds a class built through a no-arg constructor (bean models and inputs, Groovy inputs), whose fields start `null` |

**Bean models.** With `modelStyle` `BEAN` each object type is a `public final` class with `@Generated` and `@Introspected` (and the `@GraphQLType` rename and the model annotations of the record), a private field, `getX()` and `setX(x)` for each field in schema order (`getX()` also for a `boolean`), and `equals`, `hashCode` and `toString` over the fields. A field with arguments is not a property. The nullability annotations, the Javadoc and `@Deprecated` are the ones of the record. An input follows `inputStyle`, not `modelStyle`.

**Bean constructors.** With `beanConstructor` `ALL_ARGS` (and `modelStyle` `BEAN`) a Java bean has a public no-arg constructor, so `new Book()` and the setters keep working, and a public constructor that takes every property in schema field order, with the exact field types (a primitive for a non-null `Int`, `Float` or `Boolean`, the nullability annotations, no `Optional`, no defaults). A Kotlin bean is written `class Book()` with a secondary `constructor(id: String, title: String, rating: Int?) : this()` that assigns each property; the explicit empty primary constructor keeps the no-arg constructor that a secondary one would otherwise remove. A model without properties gets no extra constructor, an interface gets none, and `modelInterfaces` adds only supertypes. Groovy already has the positional constructor from `@Canonical`, so the option changes nothing there. `ALL_ARGS` with `modelStyle` `RECORD` is `invalid-option-combination`, because a record has its canonical constructor. The library never instantiates a model, so no constructor is marked for introspection.

**Input beans.** With `inputStyle` `BEAN` a Java input is a `public final` class with `@Generated` and `@Introspected`, a private field, `getX()` and `setX(x)` for each field in schema order, `equals`, `hashCode` and `toString` over the fields, a public no-arg constructor and a public all-args constructor in schema field order that is annotated `@io.micronaut.core.annotation.Creator`. The annotation makes the introspection select the all-args constructor, so the binding index entry `new BookInput(...)` and the input converter keep the constructor path of a record and the library never calls a setter on an input; the setters and the no-arg constructor are for application code, such as `new BookInput()` followed by `setTitle(...)`. The parameters of the all-args constructor have the names of the bean properties (`title` for the field `Title`, `AB` for `aB`), which is how the converter hands every field to the constructor; a name that would be a Java keyword is `reserved-name`. A field that is an `ArgumentValue` keeps that type in the field, the getter, the setter and both constructors, and the no-arg constructor starts it as `ArgumentValue.omitted()`; a setter accepts `null`, so use `ArgumentValue.omitted()` for "not sent". A mapped directive annotation (a guard, a validation constraint) goes on the getter, as for a bean model. A Kotlin input is the data class of the record style with `var` instead of `val`, with the same primary constructor and defaults. Groovy inputs are mutable classes in every style, so the option changes nothing there. An input without fields has the implicit constructor only. The option is independent of `modelStyle` and `beanConstructor`: a bean input always has both constructors, because the all-args one carries the runtime path. To reproduce the output of a generator that writes mutable beans with all-args constructors for object and input types, set `modelStyle` `BEAN`, `beanConstructor` `ALL_ARGS` and `inputStyle` `BEAN`.

A bound input is a new object for each request and the library does not cache or share it, but a bean input has value-based `equals` and `hashCode`, like a record. An input that is used as a key of a data loader and is changed after `load` is no longer found under its key, and a cache that outlives the request keeps the stale entry: treat a bound input as read-only and copy it before you change it.

**Compatibility preset.** `compatibility` `THIRD_PARTY_CODEGEN` is a set of defaults, not a mode of the emitters: the builder gives `modelStyle`, `resolverReturnType`, `environmentParameter` and `throwsException` the values `BEAN`, `COMPLETION_STAGE`, `true` and `true` when they are not set, whatever the order of the calls. A value that is set wins, also when it equals the default of the option. `toMap()` writes `compatibility` and, of those four, only the values that differ from the preset, so `fromMap(toMap(options))` gives back equal options; the Maven parameters and the Gradle properties of the four are therefore unset by default, which is how an explicit value is told from none. The preset needs mode `SERVER`.

**Client preset.** `compatibility` `GENERATED_TYPES_CLIENT` works the same way for client mode: the builder gives `clientStyle`, `clientPackageLayout`, `operationPackages`, `unmappedScalars` and `deprecatedRequiredInputs` the values `APOLLO_LEGACY`, `SPLIT`, `SOURCE`, `OBJECT` and `ALLOW` when they are not set, whatever the order of the calls, and a value that is set wins, also when it equals the default of the option. `toMap()` writes `compatibility` and only the values that differ from the preset. The preset needs mode `CLIENT`; `THIRD_PARTY_CODEGEN` needs `SERVER`, and each reports `invalid-option-combination` in the other mode.

**Inputs.** The Java emitter writes one record for each input type in `modelPackage`, whatever the `modelStyle`: an input is a record unless `inputStyle` is `BEAN` (see Input beans). The record has `@Generated` (no date) and `@Introspected`, which is all the library needs to build it through its canonical constructor. A
`@GraphQLInput` annotation is not needed and is not written. The documentation rules and the type rules of the object model records apply, with these differences.

| Rule | Result |
| --- | --- |
| Components | The input fields in schema order, the fields of an extension after those of the base definition |
| A non-null field | Its type, a primitive for `Int`, `Float` and `Boolean`; a non-null field with a default value is the same, because the server applies the default |
| A nullable field | The `nullableAnnotation` on the type (`@Nullable String`), and a reference type; a left-out field and an explicit `null` are both `null` |
| `inputOmission` `ARGUMENT_VALUE` | A nullable field that `omissionFields` selects is `ArgumentValue<T>` of its reference type, which tells a left-out field from an explicit `null`; a list keeps the nullability of its elements (`ArgumentValue<List<@Nullable String>>`). A non-null field is never an `ArgumentValue`. Server mode only |
| `omissionFields` | `Type.field` selects one field, `Type.*` every field of a type, `*.field` a field of that name in every input type, and `*.*` everything; empty selects every nullable field. An entry that selects no nullable field is the warning `unused-omission-field` |
| Equality | A record has value equality (`equals`, `hashCode`, `toString`), and so does `ArgumentValue`, so an input is usable as a key of a data loader |
| Width | Java and Groovy input constructors allow 254 parameter slots; a Kotlin server input data class allows 255 slots in its `copy$default` method, including default masks, receiver and marker. An input over its language's limit is `input-too-wide`; split it, or map it to a hand-written class with `typeMappings` |

The runtime needs no option for omission: an `ArgumentValue` component is detected on its own (the option `micronaut.graphql.tools.input.detect-omission` is removed, see the
guide), and a record without one pays nothing for it.

**Enums.** In server mode an enum is `@Introspected`, because the library binds an enum through its introspection and fails the startup with
`[class-not-introspected]` for one without it; a client mode enum carries no annotation.

**Unions and interfaces.** The Java emitter writes one interface in `modelPackage` for each union, each interface type and each object type
that `interfaceTypes` selects. A sealed one is `public sealed interface X permits A, B`, listing its `members` in schema order; every
member implements it, and a record is implicitly final, so a `switch` over the interface needs no `default` branch (a pattern `switch`
needs Java 21) and a new member makes the `switch` fail to compile. An interface that is not sealed but is a member of a sealed one
(an interface type that no type implements, or an object type that `interfaceTypes` selects) is `non-sealed`, which Java requires. The
sealed interfaces are in one package, as Java needs without a named module.

| Rule | Result |
| --- | --- |
| `sealedAbstractTypes` `AUTO` | Sealed when every member is a generated type and the union has no member that `interfaceTypes` selects; otherwise a plain interface, and the warning `mapped-member`, `root-operation-member` or `selected-member` explains omitted members |
| `sealedAbstractTypes` `NEVER` | A plain interface; `root-operation-member` still reports root types whose relation is omitted, while other sealing diagnostics are suppressed |
| Accessors | One abstract method named like the field for each field without arguments, with the type rules of the record components (the boxed class for a strengthened scalar, the element type of the interface for a narrowed list, the `nullableAnnotation` on a nullable type); a union has none |
| Extending | An interface that implements an interface extends it, and re-declares its fields |
| Annotations | `@Generated`, and for an interface with accessors `@Introspected` and `@AccessorsStyle(readPrefixes = "")`, because the library reads the properties of an interface through its own introspection and the accessors have no `get` prefix |
| Docs | The description is the Javadoc of the interface and of each accessor; a deprecation is `@Deprecated` with a `@deprecated` line |
| Resolver contracts | Never sealed: Micronaut AOP subclasses the implementations |

Hand-written classes cannot join a sealed interface; with `NEVER`, or with a member mapped to an external class, the interface is open
and a class implements it directly.

**Object types as open interfaces.** An `interfaceTypes` entry is the SDL name of an object type (`Entity`) or a directive name with a
leading `@` (`@open`), which selects every object type that applies the directive; an entry that selects nothing is the warning
`unused-interface-type`, and a type that two entries select is written once. A selected type is not a record: it is an interface with the
annotations and the accessors above, and it extends the interfaces that it implements. It is `non-sealed` when a sealed interface permits
it, so a hand-written class or a record implements it. The accessors follow the model style by default: the fluent accessors of the `RECORD` style
(`name()`, with `@AccessorsStyle(readPrefixes = "")`), and the `BEAN` style writes `getName()` and no `@AccessorsStyle`. The option `interfaceAccessors` sets them apart from `modelStyle`: `FLUENT` gives a server with `BEAN` models interfaces that a hand-written record implements, and `BEAN` the reverse. A getter that only an implementation declares is not a property of the GraphQL type. The marker directive is
declared in the schema, and the runtime lists it in `micronaut.graphql.tools.allow.inert-directives`, because nothing wires it.

**Name constants.** With `nameConstants` other than `NONE`, the rules emit name classes in `namesPackage`. Each object, interface and input
type gets one class `<Type>Names` (or `<generated name>Names` with a prefix or suffix), with the constant `TYPE` holding the SDL type name and
one constant for each field, so that a constant change recompiles only that type's users. The root types get one class each too. The
names of the enums, unions and scalars, and under `TYPES` the names of every type, are constants of the class `GraphQLTypeNames`. A constant
holds its SDL name; its identifier is the name in upper case with an underscore before each word (`fooBar` gives `FOO_BAR`, and
`HTTPStatus` gives `HTTP_STATUS`), except the SDL name `_`, which gives `UNDERSCORE`. Two names of one class with the same identifier are a
`name-collision` error that names both schema locations. A field named `type` would clash with the constant `TYPE`, so its constant is
`TYPE_FIELD` (a field named `typeField` in the same type then collides with it and is the error).
Argument names have no constants yet.

## Client mode and the operation IR

With `mode` `CLIENT` the generator reads operation documents as well as the schema and fills the IR nodes of the package
`io.micronaut.graphql.tools.codegen.ir.client`: `OperationDocument`, `Variable`, `SelectionSet` (with `SelectedField`,
`SelectedArgument`, `InlineFragment` and `FragmentSpread`) and `FragmentDefinition`. Client mode lists only the enums, inputs and
custom scalars that an operation reaches (through its variables and the fields it selects), so a custom scalar that no operation uses
needs no mapping; it has no resolver contract and no name constants. The Java emitter writes these nodes as the client models, described under "Client models" below.

**Operation documents.** The documents come from a directory (`withOperationDirectory`, or, without any operation input, the schema
directory, where the compile-time checks look for them), from several directories (`withOperationDirectories`, or `OperationInput.directories`:
a map from a label to a directory, so that a directory of the module and one of another project can be read together), from files
(`withOperationFiles`) or from text (`withOperationSources`, or the `OperationInput` argument of `IrBuilder`); the four are alternatives.
The path of a document of several directories is its label, `/` and its path relative to its directory, so the one diagnostic of two operations of
one name names both files; a file that two directories reach is read once, a directory that selects nothing is no problem while another one
selects a document, and a directory that does not exist is an error. The files of a directory are those whose path relative to it matches
a glob of `operationIncludes` (default `**/*.graphql`) and no glob of `operationExcludes`, with the globs of `includes` and `excludes`.
Files and text are used as given. Every form reads the documents in the order of their relative paths in UTF-8 bytes, an operation is
in the order of its document, and the same documents in any order give the same IR. An operation needs a name, which names its request
class; an operation or fragment name that two places define is an error.

**One document for the generator and the checks.** For each operation the generator assembles the document as the compile-time checks of
the processor do, and a test compares the two. The operation and the fragments it uses, transitively, become one document that
graphql-java validates against the schema (`operation-invalid` lists what it reports); `__typename` is then put first in every selection
set of an interface or a union that does not select it (the polymorphic result needs it to choose the member, and an alias of
`__typename` is the error `reserved-typename-alias`); the document is printed compactly, the operation first and then its fragments in the
order of their names. `OperationDocument.documentText` is that text and `documentHash` is the SHA-256 of its UTF-8 bytes as 64
lower-case hex digits. The generator builds the schema that validates the documents on a thread with a large stack, as the checks do,
so a long chain of type references is a diagnostic and not a crash. The generator does not call the code of the checks, because this module depends on no other module of the repository; `ClientProcessorEqualitySpec` runs the checks of `graphql-tools-binding` over the same files and compares the text, the hash, the variables and the payload, so a change to the rules is made in both places. `payload` is `FIELD` when the operation selects one root field by
its response key (through fragments), and `DATA` otherwise.

**Variables and presence.** A `Variable` has the type of its declaration, its default value in GraphQL syntax and a `Presence`, which
holds for `InputField` too, in every mode: `REQUIRED` for a non-null type without a default, `OMITTABLE` for a non-null type with a
default (the key may be left out and is never `null`), and `TRI_STATE` for a nullable type, with or without a default, where a left-out key, an explicit `null`
and a value mean three things (an argument that a variable fills is left out when the variable is not provided, and the default of the
argument or of the variable then applies). The Java emitter of client mode writes a component of `TRI_STATE` or `OMITTABLE` as an
`InputValue<T>` (`io.micronaut.graphql.tools.client`, the client's counterpart of the server's `ArgumentValue`, which the client cannot
use because it does not depend on the server runtime): `InputValue.omitted()` writes no key, `InputValue.nullValue()` writes `null` and
`InputValue.of(value)` writes the value, in the variables record and in every input record, at any depth and in lists. `T` is the type
of the position without the outer nullable annotation, with the annotation kept on the nullable elements of a list. A `REQUIRED` component
keeps its own type, so it cannot be left out, and a variables or input record with a component carries `@JsonInclude(NON_ABSENT)`,
which leaves out an omitted `InputValue` whatever inclusion Micronaut Serialization is configured with and keeps a required empty list.

**Selections.** `SelectionSet` keeps the fields, the inline fragments and the fragment spreads of the assembled document, each with its
directives. A `SelectedField` has its alias, the schema type and its arguments as the document writes them; a field with a selection
set refers to its schema type by name, because its generated type belongs to the result models.

**Result models.** The result models are ordinary `ModelType` and `AbstractType` nodes, derived from the selection sets and named by
the path from the operation (with `typeNamePrefix` and `typeNameSuffix` around each name). For the operation `GetUser` the request is
`GetUser`, its variables `GetUserVariables` and, when the payload is `DATA`, the `data` object `GetUserData`; a field below `data`
or a root field of a `FIELD` payload is named by the path of its parent and its response key (`GetUserUser`, `GetUserUserPosts`).
The components of a record are named by the response key, so the name of the property in the response is the name of the component;
the `sdlName` of a field is the name in the schema. The `sdlName` of a result model is the schema type its selection is on.

- A selection set on an object type is one record with the fields it selects, merged by response key, through inline fragments and
  spreads that apply to the type.
- A selection set on an interface or a union is a sealed `AbstractType` (the interface carries the fields selected on the abstract type,
  `__typename` first), one record for each object type that a type condition of the selection singles out, in schema order, and a record
  `<path>Other` for every other object type, so a response with a type the client does not know still decodes. The records are the
  `members` of the sealed interface; a record is in `implemented` of the interface, or in `memberOf` when the type is a union. The
  `sdlName` of a member is the object type, which the emitter matches with `__typename`, and the `Other` record has the `sdlName` of the
  abstract type.
  The emitter makes the `Other` record implement `OtherType` of the client module, in both client styles.
- A named fragment is an `AbstractType` of the kind `INTERFACE` with the same names as its `FragmentDefinition`, and every record that
  spreads it implements it, so a function can take any record of the fragment. A fragment that selects a nested object gets its own types
  for it, named by the path from the fragment, and a record that selects exactly that shares them. Java generics are invariant, so a record implements the
  interface of a fragment only when each of its fields has the same type there, and a field with a selection set selects exactly what the
  interface selects; when it does not, the record keeps all the fields, does not implement the interface, and the warning
  `fragment-interface-skipped` says which field differs. For the same reason a field with a selection set that a record of an abstract
  selection extends is not declared on the sealed interface.
- A field that carries `@skip` or `@include`, or sits in an inline fragment or a spread that does, is absent from the response when it is
  skipped even when its schema type is non-null, so its type is nullable and an emitter never turns it into a primitive that reads
  `0` or `false`. A field that another selection of the same record always selects stays non-null. The same holds below a field that is selected more than once: the fields of an occurrence that carries `@skip` or `@include` can be missing from the merged object, so they are nullable. An introspection field at the root (`__schema`, `__type`) is the error `operation-invalid`; `__typename` at the root is a `String`. The field keeps the directives, and so does the
  `SelectedField`.
- A leaf field is a `Builtin`, a `Mapped` class (`typeMappings`, also `Type.field`, the same as the server) or a reference to an enum that the
  generator emits.

## Client models

With `mode` `CLIENT` the Java emitter (`ClientEmitter`) turns the client IR into sources for Java, Kotlin and Groovy callers, in the package that the IR names
(`modelPackage`, which is one package for a client schema), with one `package-info.java` that is `@NullMarked` when `nullableAnnotation` is a JSpecify annotation. Every
type has `@Generated` (no date, or none when `generatedAnnotation` is empty) and is `@Serdeable`; the output has no Jackson databind type and no
transport code. The names are the ones that the IR gives, so `typeNamePrefix` and `typeNameSuffix` apply. `modelStyle` has no effect: client models are records.

| IR node | Emitted |
| --- | --- |
| Operation | The request class `<Operation>` and the record `<Operation>Variables` |
| Selection set on an object type | A record with a component for each response key (an alias is the component name), in the order of the selection; `__typename` is a component of the records of an abstract selection |
| Selection on an interface or union | A `sealed interface` that `permits` the records, with `@JsonTypeInfo(use = NAME, property = "__typename", visible = true, defaultImpl = <Other record>)` and `@JsonSubTypes` naming each object type, and a record `<path>Other` for the types that the selection does not name; a response with a type that the client does not know is read as that record, which keeps `__typename` |
| Fragment | An interface with the accessors of its fields, implemented by every record that spreads it (and the warning `fragment-interface-skipped` when a record cannot). The legacy style writes a record of the fragment package instead, or a sealed interface with `As` members for a fragment on an abstract type with type-specific selections (see below) |
| Input object | A record with a component for each field; a nullable field, and a non-null field with a default, is a reference type annotated as nullable, left out of the request when it is `null` |
| Enum | An enum with the constants of the schema and one more, `UNKNOWN__`, marked `@JsonEnumDefaultValue`; a nested `Fallback` deserializer reads a name that no constant has as `UNKNOWN__`, because Micronaut Serialization has no default constant of its own. The name is `UNKNOWN__` followed by underscores until it is not a value of the schema |

A `@skip` or `@include` field, and a nullable schema field, is a nullable component, so a primitive never reads an absent value as `0` or `false`. A non-null `Int`, `Float` or `Boolean` that no directive can remove is a primitive.

**Identifiers.** In client mode, for every style and without an option, a field, response key, input field or variable name that is a Java keyword or a reserved literal gets a trailing underscore (`case` becomes `case_`), and a name that starts with a capital letter starts with the lower-case letter (`OrderId` becomes `orderId`, `ID` becomes `iD`); the escaped keyword is checked after the lower-casing, so `Class` becomes `class_`. The record component, the accessor, the setter and the parameter of a declarative client method use the identifier. The wire name stays the name of the schema or of the document: the component has `@JsonProperty("<wire name>")`, and a client method parameter has `@GraphQLVariable("<variable name>")`. Names that need neither rule keep their output. Two names of one type that become the same identifier are the error `client-name-collision` that names both. Enum value names are not changed.

**The request class.** It is a final class that describes an operation and sends nothing. It implements `io.micronaut.graphql.tools.client.OperationDescriptor<Variables, Result>` (#908), so `GraphQLHttpClient` executes it and a transport of your own decodes its replies with the decoders of the interface, which are default methods of the client module:

| Member | Holds |
| --- | --- |
| `NAME`, `getName()` | The operation name |
| `DOCUMENT`, `getDocument()` | The assembled document, a compile-time constant, so that `@GraphQLOperation(GetUser.DOCUMENT)` works |
| `HASH`, `getHash()` | The SHA-256 of the document, 64 lower-case hexadecimal digits |
| `TYPE`, `getKind()` | `io.micronaut.graphql.tools.client.OperationType`: `QUERY`, `MUTATION` or `SUBSCRIPTION` |
| `FIELD`, `getRootField()` | The response key of the one root field, for an operation whose payload is that field; absent when the payload is the `data` object, and `getRootField()` returns `null` then |
| `RESULT`, `getResultType()` | The `Argument` of the payload: the value of the root field, or the `data` object |
| `DATA` | The `Argument` that the `data` object of the response is read as: `RESULT` for a `data` payload, and a `Map` from `FIELD` to the value for a field payload, so `GraphQLRequest.builder(GetUser.DATA)` works with the low-level client |
| `getVariables()` | The variables record; the constructor takes it, and an operation without variables also has a constructor without arguments |

A subscription operation is the same class with `TYPE` `SUBSCRIPTION` and its result record; the transport is not part of the generated code. The request class has `equals`, `hashCode` and `toString` over the variables. The members above are the ones that
later work builds on: the scalar wire mappings change the types of the components or add members, and do not rename these.

**What the generated sources compile against.** The client module and the JSON implementation of Micronaut Serialization (`io.micronaut.serde:micronaut-serde-jackson`, which the client needs anyway) are enough: the client module exposes JSpecify (`org.jspecify:jspecify`, an annotation-only jar) as an API dependency, Micronaut Serialization
brings the Jackson annotations that the compile-time checks read for the polymorphic types and the enum default constant, and `Argument` and `Singleton` come with the Micronaut APIs. `ClientEmitterSpec` compiles the output against exactly that class path, with the processors of the compile-time checks over declarative client methods that use the result types, so
the result types pass the checks of the processor (`client-result-shape`, `client-variable-type`), and calls the types from Java and Kotlin. A Kotlin caller reads the nullability, matches the sealed interfaces without an `else`, and uses the components of a record as properties; the accessors of an interface are methods in Kotlin.

**Client styles.** The option `clientStyle` picks the shapes of one generation, and a generation is one client with its own package, so two
clients of one project use two specs (Gradle) or two executions (Maven) with two packages. `DEFAULT` is the record style above.
`APOLLO_LEGACY` copies the shapes of the older generated-types client libraries, and imports no type of them. The request class is named
`<Operation>Query`, `<Operation>Mutation` or `<Operation>Subscription`, in the model package, and the kind is appended only when the operation name does not
end with it (`LibraryCreateBook` gives `LibraryCreateBookMutation`, `GetOrdersByQuery` stays). The variables record `Variables`, the data record `Data` and
the result types of the operation are static nested types of the request class, and inputs and enums stay top-level types with the names of the schema. The
descriptor has `Data` as its result type and no root field, so the response holds the `Data` record with one accessor for each root field. The option needs
mode `CLIENT` (`invalid-option-combination` otherwise). The request class and every input record also get a static `builder()` and a nested `Builder` (`ClientBuilders`): a plain setter for each position (`null` is an explicit null), an `Input` setter that takes an `InputValue` and an `IfNotNull` setter that takes the value and changes nothing for `null`, both for a position that may be left out (it starts omitted), and a `build()` that throws `IllegalStateException` for a required position that was not set or is `null`; `ClientBuildersSpec` covers it from Java, Kotlin and Groovy. The emitter keeps the lowering of the selections, the presence wrappers, the scalar codecs and the
descriptor for every style; a style decides the names, the nesting and the payload, which the IR carries (a nested type has the names of its enclosing types
joined with dots in its simple name).

**Package layout of the legacy style.** `clientPackageLayout` and `operationPackages` (both need `clientStyle` `APOLLO_LEGACY`, and `invalid-option-combination` otherwise) choose
the packages of the generated types. `FLAT`, the default, writes every top-level type to `modelPackage`. `SPLIT` writes the request classes to `modelPackage`, the inputs, the
enums and the scalar codec classes to `typePackage` (default `<modelPackage>.type`) and the fragments to `fragmentPackage` (default `<modelPackage>.fragment`); the types that a
fragment's selections need follow the fragment, and the types nested in a request class follow the request class. `operationPackages` `SOURCE` moves a request class to `<modelPackage>`
followed by the dotted directory of its document relative to its operation directory (`query/FindBook.graphql` gives `<modelPackage>.query`; a document at the root stays in `modelPackage`;
with several operation directories the label of the directory is the first segment). A directory segment that is not a Java package name fails with `invalid-operation-package`. The
collision check of the generated names runs for each package and names it, so an operation and a fragment of one simple name coexist in `SPLIT` and fail with `name-collision` in `FLAT`.
Every generated package has its `package-info.java`, and no package-private member of a generated type is used from another package. `ClientPackageLayoutSpec` covers it, and
`LegacyPackagesSpec` compares the package of every top-level type with the legacy generator.

**Nested type names of the legacy style.** The name of a nested result type is the name that the legacy generator gives it for the same document, because callers
refer to these types by name. The name is the response key of the selection (the alias when there is one), singularised when the selection is a list (`books`
gives `Book`, `addresses` `Address`, `statuses` `Status`, `data` stays `Data`) and with its first letter in upper case. The names of one operation are unique among
all its nested types, wherever they sit: a second type that would be `Data` is `Data1`, the next `Data2`, counted in the order of the document, depth first, so a
selection takes its name before the selections below it. `Data`, `Variables`, `Builder` and the name of the request class are taken from the start, so a selection
with one of these keys gets the next counter. An abstract selection that has type conditions is a sealed interface named by its key, with one type named `As` and the
type of the condition for each condition in the order of the document and one named `As` and the abstract type for the rest; each of them has the types of its
own fields, so the fields with a selection set are not on the sealed interface, and the type below such a field is made for the interface too, as the legacy
generator does. An abstract selection without a type condition is one type. The names do not depend on other operations or on the order of the documents.
A named fragment is a class of its own with the nested names of this algorithm (see below), and none of its types is nested in a request class.

**Result types of the legacy style.** A result type is a record, as in the default style: each field is a component, so the accessor is named after the response
key (`createBook()`, `data()`, `error()`), and the records are `@Serdeable` with the nullability annotation of the generation. Every result record has a
`__typename` component (accessor `__typename()`), and the document always selects it: the generator puts `__typename` into the root of a query or a mutation and
into every selection set of a field (the root of a subscription cannot select it, so there the `Data` record has the component as a nullable value that stays
`null`). A caller tests the member of a union or an interface with `instanceof` or a pattern `switch` over the sealed interface, which needs no `default`; a type
that the selection does not name, and a `__typename` that the client does not know, are read as the `As` record of the abstract type. An enum has `rawValue()`
(the value as the schema spells it), a static `safeValueOf(String)` and the constant `$UNKNOWN`, which a value that the client does not know reads as; the
default style keeps `UNKNOWN__` and has none of the three. `LegacyResultTypesSpec` generates a library schema with a payload, a union and an interface, compiles
it and decodes the replies of an embedded server.

**Fragments of the legacy style.** A record that spreads fragments in its own selection set (not through another fragment, and not under `@skip` or `@include`)
has a last component `fragments`, the nested record `Fragments` of that record, with one accessor for each spread fragment, named after the fragment with a
lower-case first letter (`fragments().bookDetails()`). The plain components keep working: the fields of the fragments are also fields of the record.
A named fragment is one class, a record, in the fragment package (`<modelPackage>` for the layout `FLAT`), named like the fragment with a capital first
letter, generated once for the whole client: the holder of every selection of every operation that spreads it returns that class, and no record of a
selection implements it (the interface of the default style cannot keep the name of the class). Its nested types are static nested types named by the
algorithm above with the counter of the fragment class (the name of the class is taken from the start, and the order is the document order of the
fragment), so `fragment ShelfParts on Shelf { items { id owner { name } ...ItemParts } owner { name } nodes { id next { id } } }` has the nested
`Item`, `Owner`, `Owner1`, `Node` and `Next`. A fragment class that spreads fragments is also a reader, so `Wire`, `Reader` and `Fragments` are taken in it as well, and a selection with one of these keys gets a counter. A nested type of the fragment that spreads fragments, and the fragment itself when it spreads another
fragment, has its own `Fragments` holder (`ShelfParts.Item.Fragments`), and an abstract selection below the fragment is a nested sealed interface with
`As` members, as in a request class. A field of a selection that selects exactly what the fragment selects has the nested type of the fragment, so a
helper typed `ShelfParts.Item` takes the value of every operation that spreads the fragment; a selection that merges other fields into it gets nested
types of its own in the request class. A fragment on an interface or a union without a type-specific selection is a class of the fields that every type of the fragment has. The first letter of the class of a fragment, an input, an enum or an operation is capitalised in this style, and the document keeps the spelling of the schema (`bookDetails` is the class `BookDetails`). Two fragments whose names have one capitalised form, or a fragment whose class has the name of another type of
its package, fail with `name-collision` and name the package; a fragment can never collide with a result type, because those are nested.

**Fragments on an abstract type (legacy style).** A fragment on an interface or a union whose selection has a type condition (an inline fragment, or a
spread of a fragment on another type) is not a record but a `sealed interface` of the fragment package, named like the fragment, that declares the common
fields (the fields with a scalar type, and `__typename`) and `permits` its nested members. There is one member for each type condition in the order of
the document, named `As` and the type of the condition (`SearchDetails.AsBook`, and `TitledDetails.AsTitled` for a condition on an interface), and one
named `As` and the type of the fragment for the other types (`SearchDetails.AsSearchResult`), as the legacy generator names them; the type below a field
of the fragment is nested in the interface (`NodeDetails.Author`) and named by the algorithm above, each member having the types of its own fields. The
value that `fragments()` returns is read through `__typename`: an object type is read as the member of its own condition, else as the first condition
that names it (the member of a condition on an interface is read for every object type of it that has no condition of its own), and every other type as
the member of the fragment's own type, so a caller casts the value to a member, or tests it with a pattern, to read the type-specific fields. A member
ignores the properties that it does not have, like the root of any fragment class, and a member whose selection spreads fragments has a holder and a
decoder of its own. The fields that a second, overlapping interface condition selects for an object type are not in the member that reads that type; the
member of the selection that spreads the fragment has them. A fragment on an abstract type with no type condition stays a class. The default style makes the
interface of a fragment as before. `LegacyFragmentAbstractSpec` covers it: a golden snapshot, the member names against the legacy generator for a union,
an interface and a condition on an interface, and the decode of the replies of an embedded server.

The component `fragments` is not part of the reply and is left out when a record is written. In the IR the component is a `Field` of the type of the holder
record, `ModelType.fragments()` names that record, and the fragment classes and the holders are ordinary models, and the nested types of a fragment class have the class as their enclosing type.

A fragment spread reads the same JSON object as the selection it sits in, and the two have names in common (`__typename` at least), so the record cannot take the
fragments as unwrapped components: Micronaut Serialization refuses an unwrapped record whose property names overlap the outer record. A record that has a holder
is instead read by its own deserializer, a nested `Reader`, which reads the object into a tree once and decodes the nested record `Wire` (the plain components)
and each fragment class from it with `JsonMapper`; a record with no fragments keeps the generated deserializer, and the tree does not appear in any
generated model. A fragment class ignores the properties that it does not have at its root, whatever `ignore-unknown` says. In this style the records that it reaches through its fields ignore them too, its nested records and the members of a sealed interface, so an operation that selects more fields below a fragment than the fragment does still decodes (#986). The default style keeps the nested records strict. A sealed interface that has such a member has
a `Reader` as well, which reads the member that `__typename` names, because a lookup of the deserializer of the interface would otherwise find the readers
of the members. A selection with the response key `fragments`, or a record whose own name is `Wire`, `Reader` or `Fragments`, is the error
`client-name-collision`; give the field an alias. `LegacyFragmentsSpec` generates a schema with fragments on objects, a union and an interface, compiles the output
and decodes the replies of an embedded server. `LegacyFragmentClassesSpec` covers the fragment classes: a golden snapshot, the nested names of every fragment class and request class
against the legacy generator, two operations that share one fragment class, fragments inside fragments, lists and abstract selections, and the collisions.

## Packages

Each package has a `package-info.java`. See the [API map](../CONTRIBUTING.md#api-map).

| Package | Audience | Holds |
| --- | --- | --- |
| `io.micronaut.graphql.tools.codegen` | Build-tool surface | `GraphQLCodeGenerator`, `Options`, its enums, `OptionsResult`, `GenerationResult`, `GeneratedFile`, `Diagnostic` and `Origin` |
| `io.micronaut.graphql.tools.codegen.schema` | Build-tool surface | `IrBuilder`, `IrResult`, `SchemaSource`, `OperationInput`, `SchemaFileSelector`, `ScalarPresets` and `TypeMappingsFile`; the loader and the rules are package-private |
| `io.micronaut.graphql.tools.codegen.download` | Build-tool surface | `SchemaDownload`, `SchemaDownloadRequest` and `SchemaDownloadException`; the HTTP exchange, the JSON reader and the conversion are package-private |
| `io.micronaut.graphql.tools.codegen.ir` | Build-tool surface | The IR nodes (`Ir`, `ModelType`, `InputType`, `EnumType`, `AbstractType`, `ScalarType`, `ResolverContract`, `Field`, `Argument` and the rest) and `IrSnapshot` |
| `io.micronaut.graphql.tools.codegen.ir.shared` | Build-tool surface | The pieces of the nodes: `Names`, `Docs`, `AppliedDirective`, `TypeRef`, `BuiltinScalar`, `Coordinate`, `Operation`, `Presence` and `Wrapper` |
| `io.micronaut.graphql.tools.codegen.ir.client` | Build-tool surface | The nodes of client mode: `OperationDocument`, `Variable`, `Payload`, `SelectionSet`, `SelectedField`, `SelectedArgument`, `InlineFragment`, `FragmentSpread` and `FragmentDefinition` |

## Who uses it

The Gradle plugin and the Maven plugin of the library, and any build step that generates sources from a schema. An
application does not depend on it.

## Public and internal

- The packages above are build-tool surface, not library API. The supported surface is the generator options of the codegen
  guide. The `public` Java types are build-tool internals, not frozen for 1.0: `api/micronaut-graphql-tools-codegen.api` lists them
  as they are (`apiCheck`), and a change to that file is not by itself a breaking change. The helpers of the string form, the validation, the loader and the rules are package-private.
- The API names no Gradle, Maven, Micronaut or graphql-java type.

## Relation to other modules

- Depends on graphql-java (`api`, used for the parser, and in client mode to build the schema and validate the operations as the compile-time checks do), on the Micronaut sourcegen generator (`implementation`,
  non-transitive: only its JavaPoet fork is used, and the fork runs with the JDK alone) and on KotlinPoet (`implementation`).
  The Micronaut platform manages the versions of the last two, so none is declared here and the version catalog has no entry
  for them. They stay on the generator classpath of the plugins and never reach an application.
- It does not depend on `graphql-tools`, `graphql-tools-binding` or any other module of this repository, and no Gradle, Maven
  or Micronaut runtime artifact is on its classpath.
- It is published with the other library modules and managed by `graphql-tools-bom`.

## Build and test

Run from the repository root:

```
./gradlew :micronaut-graphql-tools-codegen:check
```

The module compiles with `--release 25`, so the check runs on JDK 25, and on both ends of the graphql-java range
(`-PgraphqlJavaLeg=floor` and `-PgraphqlJavaLeg=ceiling`). `OptionsSpec` covers the defaults, the round trip of the string form
and the diagnostics, `OptionsDocumentationSpec` checks that every option is documented with its default,
and `GraphQLCodeGeneratorSpec` covers the entry point. `SchemaLoaderSpec` covers discovery, globs, sorting, de-duplication,
skipped files and the merge errors; `IrStructureSpec` the nodes; `IrDiagnosticsSpec` each failure with its text and location;
`IrDeterminismSpec` the identical IR for any file order and a schema of 1,000 types and 20,000 fields; `NodeTextSpec` the escaping; and
`IrGoldenSpec` compares the IR text snapshots of the sample schema through the golden harness, in
`src/test/resources/golden/ir-sample-default` and `ir-sample-styled`. Client mode: `ClientOperationSpec` covers the operations, the
presence, the skip and include rules, the abstract selections and the fragments; `ClientDocumentsSpec` the discovery of the documents and
their diagnostics; `ClientIrGoldenSpec` the IR text snapshot of the schema `src/test/resources/schema/client` (`ir-client-default`); and
`ClientProcessorEqualitySpec` the equality of the document and the hash with the assembled document of the compile-time checks.
`ClientEmitterSpec` covers the Java emitter of client mode over the fixture `src/test/resources/schema/client-models` (golden files `golden/client-java`, determinism, the compilation against the documented class path, the compile-time checks over a declarative client, Java and Kotlin callers in `src/test/resources/client-callers`, the Kotlin compiler in a process of its own, and the decoding and encoding with Micronaut Serialization on that class path alone).
`checkNoBuildToolOrRuntimeDependency` runs as part of `check`.

The example suites use the output end to end: `config/generated-client-models.gradle.kts` runs the generator for two clients of the schema of each suite (`config/client-models/GenerateClientModels.java` is its launcher) and compiles the Java sources into the `serdeTest` source set of `test-suite-java`, `test-suite-kotlin` and `test-suite-groovy`, whose `example.codegen` tests call the real server with them, on the JVM and natively. `config/client-models/manifest/generated-model-manifest.txt` is the golden manifest that the three suites share.
