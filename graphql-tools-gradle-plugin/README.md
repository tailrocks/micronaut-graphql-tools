# micronaut-graphql-tools-gradle-plugin

Gradle project `:micronaut-graphql-tools-gradle-plugin`, folder `graphql-tools-gradle-plugin/`, artifact
`io.micronaut.graphql.tools:micronaut-graphql-tools-gradle-plugin`, plugin ids `io.micronaut.graphql.tools` and `io.micronaut.graphql.tools.client`.

## Purpose

The Gradle plugin for GraphQL code generation and bound-schema export. It maps the `graphqlTools { codegen { } }` extension onto
the options of `micronaut-graphql-tools-codegen`, runs the generator in an isolated worker, and passes the schema directories to
the compile-time processor. The `exportGraphQLSchema` task starts the application on its runtime class path and
writes the bound schema as SDL and introspection JSON, and the opt-in task `downloadGraphQLSchema` writes the SDL of a remote
endpoint, by introspection, for the client generation to read. It has no compile dependency on the Micronaut Gradle plugin, so it works
in a project that does not apply it.

```kotlin
plugins {
    java
    id("io.micronaut.graphql.tools")
}

graphqlTools {
    schemaDirs.from("src/main/resources/graphql")
    codegen {
        packageName = "example"
    }
}
```

The plugin `io.micronaut.graphql.tools.client` (`ClientConventionPlugin`) is the setup of a module that only generates a client: it applies `java-library` and the plugin above, makes every spec a `CLIENT` spec, makes `modelPackage` follow `packageName`, adds `micronaut-graphql-tools-client` as an `api` dependency and imports the BOM, and warns, without failing, when the module does not declare the processor of Micronaut Serialization. `compatibility = Compatibility.GENERATED_TYPES_CLIENT` sets the five options of a generated-types client as defaults.

The Groovy DSL is the same: `codegen { packageName = 'example' }`. An option that is an enum takes a constant of an enum of the plugin (`import io.micronaut.graphql.tools.gradle.options.Mode`, then `mode = Mode.CLIENT`). A custom scalar of client mode is one block with its class, wire form and codec, `scalars { register("Big") { type = "java.lang.Long"; wireForm = ScalarWireForm.STRING } }` (Groovy: `scalars { Big { type = 'java.lang.Long' } }`), which the plugin turns into the generator options `typeMappings.Big`, `scalarWireForms.Big` and `scalarCodecs.Big`; `typeMappings` holds the field coordinates (`Type.field`) and the classes of types that are not scalars, and a custom scalar there fails the build. Gradle 9.1 (the first Gradle that runs on JDK 25, which Micronaut 5 needs) and the current 9.x are supported.

## Responsibility

- `GraphQLToolsPlugin`: adds the extension, the configurations, one task per spec and the source set wiring.
  Generated source roots are attached after ordinary `afterEvaluate` actions so that the path guard can capture user roots first.
  Configuration that needs the destination can read the spec's or generation task's `outputDirectory`. A further callback registered
  inside an `afterEvaluate` action can run after that capture.
- `validateGraphQLPaths` and `validate<Spec>GraphQLPaths`: no-output prerequisites that reject overlap in either direction with user
  roots from any source set, schema and operation directories, and other outputs before Gradle handles generation outputs.
- `SchemaExportWiring`: registers `exportGraphQLSchema` when the Java plugin is applied. It runs after the main classes are built
  with the project Java toolchain and the application's runtime class path. It clears previous export files before starting and writes
  `build/graphql-schema/schema.graphqls` and `build/graphql-schema/introspection.json` only after the bound schema is rendered.
- `SchemaDownloadWiring`, `DownloadGraphQLSchemaTask` and `DownloadSchemaAction` (#1831): registers the opt-in task `downloadGraphQLSchema`, which posts the introspection query to `endpoint` and writes the SDL to `outputFile` (default `remote-schema.graphqls` in the first schema directory of the spec `main`). Nothing depends on it; every generation task only `mustRunAfter` it. The task is `@UntrackedTask` because its result is the state of a server, `headers` is `@Internal` (values are read when the task runs, so a provider keeps a secret out of the configuration cache entry), and the work runs in a `classLoaderIsolation` worker with `graphqlToolsCodegenClasspath` so graphql-java stays off the build class path. Every message names the endpoint as its origin followed by `(path not shown)`, and a text of the server that echoes the path has it masked, because the path can be a capability URL. The defaults are set for every task of the type, so a second task works with no more wiring. `maxResponseBytes` (default 16 MiB, at most 256 MiB) bounds the bytes of the answer; `Json` bounds the values parsed from it to one per 8 bytes of `maxResponseBytes` (2,097,152 at the default).
- `SchemaIndexWiring` and `WriteSchemaIndexTask` (#1638): when a native image plugin (`org.graalvm.buildtools.native`, `io.micronaut.graalvm` or
  `io.micronaut.application`) and the Java plugin are applied, in any order, `graphqlSchemaIndex` writes
  `META-INF/micronaut-graphql-tools/schema-index.txt` (the format that `SchemaIndex` of the runtime reads) for the `*.graphqls` files of the
  effective schema directories of the spec `main` that are under a resource root of the main source set, as classpath paths relative to that root,
  into `build/generated/resources/graphqlSchemaIndex`, which is a resource directory of the main source set (so `processResources`, the jar and the
  native image have it). It is registered after evaluation and only when the build has no task of that name and no resource directory (outside the build directory) already holds the index, so the hand-written task of the guide
  or a checked-in index keeps working and stays the only index; `graphqlTools.writeSchemaIndex = false` switches it off. The task is cacheable and its inputs are
  the relative paths of the schema directories and the sorted index paths (a content edit does not rerun it). No schema file writes no index. A build without a native image plugin has no task.
- `GraphQLToolsExtension`: `graphqlTools { }` with `addRuntimeDependency`, `writeSchemaIndex` (default `true`), `schemaDirs` and the named specs.
  `codegen { }` creates and configures the spec `main`, which does not exist until a build calls it; `codegen("client") { }` creates or configures another spec, which has its own task
  `generateClientGraphQL` and its own output directory. The task of `main` is `generateGraphQL`.
- `CodegenSpec`: the options of one generation. Each option has the name of a component of the generator's `Options` record
  and the type the record has: `Property<String>` for free text, `Property<Boolean>`, `ListProperty<String>`, `MapProperty<String, String>`,
  and `Property<E>` for an enum component, where `E` is the public enum of the package `options` (`options.client` for the options that only the client mode reads) with the same name and constants
  (`Language`, `Mode`, `Compatibility`, `ModelStyle`, `InterfaceAccessors`, `SealedAbstractTypes`, `InputOmission`, `RootContracts`, `TypeContracts`,
  `UnmappedScalars`, `NameConstants`, `ClientStyle`, `ClientPackageLayout`, `OperationPackages`, `DuplicateTypes`, `DuplicateOperations`,
  `DeprecatedRequiredInputs`,
  `ModelFinality`, `BeanConstructor`, `InputStyle`, `ScalarCompatibility`); the plugin cannot use the generator's enums, which run behind a class loader boundary, so it mirrors them
  and converts a constant to its name for the option map of the task. The Kotlin DSL assigns the constant (`client { style = ClientStyle.APOLLO_LEGACY }`);
  the Groovy DSL assigns it too, and Gradle also converts the name as a string. Every option has a convention equal to the default of the generator, so `get()` returns the effective value (those that the `compatibility` preset or `mode` change follow them, and `packageName` has none); the option map sends only the options whose value differs from it.
  The options that only client mode reads are in the nested block `client { }` (`style`, `packageLayout`, `operationPackages`, `typePackage`, `fragmentPackage`, `interfaceName`, `id`, `schema`, `generateInterface`, `generateClass`, `className`, `duplicateOperations`, `deprecatedRequiredInputs`, `unmappedScalars`, `scalarCompatibility` and `operations { dirs; includes; excludes }`). The plugin flattens the block to the generator's option keys, so the options map, the cache key and the Maven parameters do not change, and a client option set while `mode` is `SERVER` fails the task with its path, for example `client.style`. The server-only contract options stay flat. A spec test maps each nested name to the component of the `Options` record explicitly and reads the `Options` record and fails when a component has no property, a property has no component, or an enum component has
  no mirror enum with the same constants in the same order. The spec also has
  `schemaDirs` (default `graphqlTools.schemaDirs`, which defaults to `src/main/resources/graphql`; a directory that is set with `from`, `setFrom` or assignment replaces the default, and the extension and the spec have no convention on the collection), `client { operations { dirs } }` (client mode: the
  directories of the operation documents, which may be outside the project; empty means `schemaDirs`; the property is no option), `outputDirectory`
  (default `build/generated/sources/graphqlTools/<name>`), `resourcesDirectory`, `enabled` (default `true`; a disabled spec skips its task and
  adds no source directory or dependency, for switching a spec off, not for an unused `main`, which is not there) and
  `publishTypeMappings` (default `true`; `false` keeps this spec's type mappings file and codegen version stamp out of the module resources. When `generateBindingIndex` is enabled, its expected manifest is still merged into the module resources).
- Client mode: the task has `operationDirectories` as a second input (relative path sensitivity, empty directories ignored; empty in server mode,
  so a server spec has the inputs it had) and the worker gives them to the generator with `withOperationDirectories`, labelled by the path relative to the
  project directory (a diagnostic of two operations of one name shows `src/main/graphql/Books.graphql` and `../shared-operations/Books.graphql`).
  The project directory is a worker parameter and no input, because it only names files in a diagnostic. The cache key does not hold the
  location of a directory.
- `VersionAlignment`: the generation task fails, before it runs the generator, when a GraphQL tools artifact that the generator class path, the compile
  class path or the annotation processor path resolves to has another version than the plugin; the message names the configuration, the artifact
  and its version, and the `gradle dependencyInsight` command that finds the declaration.
  The resolved `configuration:name:version` list and the plugin version are inputs of the task. `GradlePluginConsumerTest` of `test-suite-build` proves it.
- `GenerateGraphQLTask`: `@CacheableTask`. Its inputs are the schema directories (relative path sensitivity; the worker selects the files with the
  generator's `SchemaFileSelector`, so `includes` and `excludes` follow the generator's globs), the options in their string form and the generator class path; its output is the output directory. It
  deletes and recreates the output directory before every run, so a type that the schema no longer has leaves no stale source.
  The output directory is a source directory that the task builds, so `compileJava`, `compileKotlin`, `kspKotlin`,
  `kaptGenerateStubsKotlin`, `compileGroovy` and `sourcesJar` run the generation first (no `mustRunAfter`), and an IDE sees the
  directory: it is added to the Java source set, the Groovy source set or the Kotlin source set (the one that the Kotlin plugin adds),
  by the `language` of the spec. The default language is `JAVA` in every project; a Kotlin or Groovy project
  that keeps it compiles the generated Java together with its own sources, `language = Language.KOTLIN` writes Kotlin sources into the Kotlin source set, and `language = Language.GROOVY` writes Groovy sources into the Groovy source set.
- Type mappings of dependencies: the task reads one file from each compile-time dependency, `META-INF/micronaut-graphql-tools/type-mappings.properties`,
  so a type that a dependency maps needs no `typeMappings` entry. The input `dependencyClasspath` is not the dependency jars but
  one directory per dependency that holds that file, or nothing: an artifact transform reduces a jar, a class directory or a
  resource directory to it. The resolvable configuration `graphqlToolsDependencyClasspath` extends `implementation` and `compileOnly`
  with the compile class path attributes and supplies the jars of modules and file dependencies. For a project dependency the
  resolvable configuration `graphqlToolsDependencyResources` asks for the `resources` variant (the assembled resources of the
  project, which the `java` plugin offers in the runtime usage), so the jar of the project is not built; only the projects of the
  compile-time graph take part, including one that only a `compileOnlyApi` of another project reaches: the projects of the
  compile-time graph are its only dependencies, added as non-transitive project dependencies when it resolves, with the capabilities of
  the variant that the compile-time graph selected, so a feature variant reads its own resources only and a runtime-only dependency
  of a project is never resolved. The input is resolved when the task runs and not when the build is configured, and a dependency
  that has no mappings file leaves the cache key unchanged when it changes. The labels of the dependencies that carry a
  mappings file are an input too (`mappingDependencyLabels`, computed when Gradle fingerprints the inputs), because they decide
  which of two duplicate mappings wins, so a new version or another coordinate of a dependency that carries a mappings file reruns the task
  even when the bytes of the file are the same; a dependency without a mappings file does not. A platform project of the compile-time
  graph is skipped, as it has no resources. A project of an included build is read from its jar as a module is, because the
  configuration cannot name it by its path, so that jar is built. Only compile-time artifacts are read: a
  runtime-only transitive dependency does not take part. With `typeMappingsFromDependencies = false` the input is empty, so the
  dependencies are neither read nor an input of the task. The views are not lenient: an unresolvable dependency fails the task with
  Gradle's message about `graphqlToolsDependencyClasspath`, as an unresolvable class path does, and a project dependency that offers
  no `resources` variant fails with Gradle's variant selection message, which names the project and
  the configuration `graphqlToolsDependencyResources`; the fix is to give the project the `java` or `java-library` plugin, or to set
  `typeMappingsFromDependencies = false`. The task copies the mappings file of each dependency into a directory of its temporary
  directory that is named after the component (`org.lib-types-1.0` for a module, `project-lib` for the project `:lib`) and the
  generator reads these in the order of the names, so the first mapping of a type wins by that order. A warning about two
  dependencies that map the same type with different classes names these directories, not a path of the Gradle transform cache.
- The generator also returns the version stamp `META-INF/micronaut-graphql-tools/codegen.properties` as a resource, and it follows `publishTypeMappings`:
  it holds the generator version and a `packages` line with the packages of the generated models, inputs, enums, scalar codecs and operation
  variables, which a client built without a mapper reads. A spec with `publishTypeMappings = false` writes no stamp, so its client needs `modelPackages(...)`.
- Each spec writes its generated resources to `resourcesDirectory` (default `build/generated/resources/graphqlTools/<name>`, a
  second `@OutputDirectory`, recreated on every run). `mergeGraphQLResources` combines the resources of all enabled specs whose
  `publishTypeMappings` is `true` into one module resource directory, so `processResources` puts one type mappings file and one codegen
  version stamp in the jar. The stamps merge into one: the specs must stamp one version (a difference fails with both spec names), and
  the `packages` line is the sorted union of theirs (`CodegenStamps`). The mappings file exists only when at least one spec generates or maps a type. Identical mappings for one
  type are coalesced; different mappings fail with both spec names.
  An enabled `generateBindingIndex` also writes its expected candidate manifest under
  `META-INF/micronaut-graphql-tools/binding-index/<resolver-package path>/binding-index.expected`, where `/` replaces `.` in the effective resolver package. `mergeGraphQLResources` copies it into the module resources even when the spec has `publishTypeMappings = false`; two specs that write the same path fail the build with their names.
- Micronaut's processors run on the generated Java through the processor of the project's language: `annotationProcessor("io.micronaut:micronaut-inject-java")`
  (Java), `ksp("io.micronaut:micronaut-inject-kotlin")` or `kapt("io.micronaut:micronaut-inject-java")` (Kotlin; both read the generated
  Java, so `annotationProcessor` next to them writes each introspection twice), and `compileOnly("io.micronaut:micronaut-inject-groovy")`
  plus `annotationProcessor("io.micronaut:micronaut-inject-java")` (Groovy, whose generated Java `compileJava` compiles). The guide page of the plugin shows the setup.
- `GenerateAction` and `GenerateParameters`: the worker (`classLoaderIsolation`). The parameters hold files and strings only;
  the worker reads the options with `Options.fromMap`, validates the options, selects the schema files, runs the generator and writes each generated file whose content changed. An
  error diagnostic fails the build with every message, naming the option or the schema file.
- `CompileTimeWiring`, `SchemaDirsArguments`: pass the effective schema directories of the spec `main` (its `schemaDirs`, else `graphqlTools.schemaDirs`, else `src/main/resources/graphql`; a build without a spec `main` gets `graphqlTools.schemaDirs` or the default) and the project directory to the processor as
  `micronaut.graphql.tools.processor.schema.dirs` and `micronaut.graphql.tools.processor.module.dir`: as `-A` options of `javac`
  (a `CommandLineArgumentProvider` that is an input of `compileJava`), as a system property of the Groovy compiler's JVM, as a `ksp`
  argument and as a `kapt` argument. A compiler is wired only when the processor (`micronaut-graphql-tools-processor`) is
  declared for it, so a project that only generates code gets no unused option. The schema directories are an input of the
  Groovy, KSP and kapt tasks, so a schema edit reruns them.

## The generator is not on any class path of the build

- The module declares the generator `compileOnly`, so the plugin's jar and its published metadata do not bring it.
- The configurations `graphqlToolsCodegen` (a bucket) and `graphqlToolsCodegenClasspath` (resolvable) hold it. The coordinate
  `io.micronaut.graphql.tools:micronaut-graphql-tools-codegen:<version>` is added at the version of the plugin.
- The worker loads the generator and its dependencies from `graphqlToolsCodegenClasspath` in a class loader of its own.
  An application's `compileClasspath` and `runtimeClasspath` never hold it.
- The generator has the version of the plugin, which is written to a resource at build time. With
  `addRuntimeDependency` (default `true`) the plugin adds `micronaut-graphql-tools` (mode `SERVER`) or
  `micronaut-graphql-tools-client` (mode `CLIENT`) of that version to `implementation`.

## Build and test

- `src/test`: Spock unit tests (`./gradlew :micronaut-graphql-tools-gradle-plugin:test`, part of `check`): option parity with the
  `Options` record, the string form, the default version, the configurations and the language inference.
- `src/functionalTest/.../SchemaIndexFunctionalSpec`: the index for the default and a custom schema folder, in the resources and the jar, for each native
  image plugin id (stood in for by a `buildSrc` plugin with those ids), the plugin order, up to date and rerun, the configuration cache, no index
  without a native image plugin, the opt-out and a build that keeps the hand-written task. `WriteSchemaIndexTaskSpec` (`src/test`) covers the task action.
- `test-suite-build/samples/gradle-plugin-download`: the download task of the guide with a header taken from a Gradle property, in both DSLs; `GradlePluginDownloadSampleTest` runs it against a local endpoint. `DownloadSchemaFunctionalSpec` covers the ordering, the configuration cache, the failures, the timeouts and the limit of the response on Gradle 9.1 and the current Gradle.
- `test-suite-build/samples/schema-export-gradle`: a Java application that runs `exportGraphQLSchema` and verifies that both files
  include the schema customizer's change (`GradleSchemaExportSampleTest` in `test-suite-build`).
- `src/functionalTest`: Gradle TestKit scenarios on the lowest supported Gradle (9.1) and the current one
  (`./gradlew :micronaut-graphql-tools-gradle-plugin:functionalTest`; it publishes the generator to `build/repo` and needs the
  network; the CI job `build tools` runs it, `check` does not). They cover the Kotlin and Groovy DSL, the generator being absent
  from the build-script and application class paths, the version of the generator, up-to-date and build-cache behavior (second run
  `UP-TO-DATE`, edit reruns, clean build `FROM-CACHE`), the stale output, the diagnostics, the type mappings of a dependency jar and of a project dependency (and that the option off reads
  none), and the compile-time wiring for javac,
  Groovy, KSP and kapt, and the source set wiring (`GeneratedSourceSetsFunctionalSpec`: Java, Kotlin plus KSP, Kotlin plus kapt and
  Groovy projects build with the language compile task alone, each compiles its own source against the generated enum, records and sealed interfaces, Micronaut introspects them, and `sourcesJar` carries the
  generated files), and the incrementality matrix (`GenerateMatrixFunctionalSpec`: for Java, Kotlin plus KSP, Kotlin plus kapt and Groovy projects, an unchanged build is
  `UP-TO-DATE`, a clean build is `FROM-CACHE`, `--configuration-cache` is stored and then reused with no violation (also across a schema project and a consuming project), and an
  edit of an unrelated source does not run the generator; for Java, a one-line edit of an unrelated file rewrites exactly one class file, a removed schema file, a removed type
  and a renamed type leave no stale source or class, and a changed option regenerates and comes back from the cache when it is reverted). The scenarios run one at a time
  (`maxParallelForks = 1`, each with a project and a build cache of its own), and the client mode scenarios (`ClientModeFunctionalSpec`: split schema files, include and exclude rules, operation roots
  outside the module, the same output for any order of files, roots and schema files, one diagnostic for two operations of one name, up to date, build cache,
  configuration cache and the regeneration of the files of one changed document; `ClientLayoutsFunctionalSpec`: canonical sources read by two projects and
  separate generation units, one spec for each client; `ClientSourceSetsFunctionalSpec`: the generated client compiles in Java, Kotlin plus KSP, Kotlin plus kapt
  and Groovy projects, is reused from the build and configuration caches and recompiles only the classes of a changed operation).
  Every scenario runs on the JDK of the build (25 or newer): Gradle 8.14 does not run on it, so 9.1 is the floor.

## Who uses it

Applications and libraries that generate Java, Kotlin or Groovy sources from GraphQL schema files in a Gradle build.

## Public and internal

The package `io.micronaut.graphql.tools.gradle` is build-tool surface, not library API: the plugin id, the `graphqlTools` extension,
its `codegen` spec and the tasks described on the Gradle plugin page of the codegen guide are supported, and its Java types are
build-tool internals, not frozen for 1.0. The generator version is pinned by the plugin version, and
`api/micronaut-graphql-tools-gradle-plugin.api` lists the signatures as they are (`apiCheck`).

## Relation to other modules

- Compiles against `micronaut-graphql-tools-codegen` (`compileOnly`) and resolves it at build time in the consuming project;
  the plugin's jar and POM do not depend on it.
- Wires the options of `micronaut-graphql-tools-processor` and adds `micronaut-graphql-tools` or `micronaut-graphql-tools-client`
  as the runtime dependency of the generated code.
- Its version is the `projectVersion` in `gradle.properties`.
