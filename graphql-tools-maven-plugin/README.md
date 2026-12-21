# micronaut-graphql-tools-maven-plugin

Gradle project `:micronaut-graphql-tools-maven-plugin`, folder `graphql-tools-maven-plugin/`, artifact
`io.micronaut.graphql.tools:micronaut-graphql-tools-maven-plugin`, goal prefix `graphql-tools`.

## Purpose

The Maven plugin for GraphQL code generation and bound-schema export. The goal `graphql-tools:generate` maps a `<configuration>` one
to one onto the options of `graphql-tools-codegen`, writes the generated sources, and adds the source directory of the language
to the project. The `graphql-tools:export-schema` goal starts the application with its runtime class path after classes are compiled and writes the
bound schema as SDL and introspection JSON. The `graphql-tools:download-schema` goal asks a remote GraphQL endpoint for its schema by
introspection and writes it as SDL for the `generate` goal to read; it has no default phase and needs the network.

## Export the bound schema

Add the goal to the plugin execution to run it during `process-classes`:

```xml
<plugin>
  <groupId>io.micronaut.graphql.tools</groupId>
  <artifactId>micronaut-graphql-tools-maven-plugin</artifactId>
  <version>${micronaut.graphql.tools.version}</version>
  <executions>
    <execution>
      <goals><goal>export-schema</goal></goals>
    </execution>
  </executions>
</plugin>
```

The goal writes `target/graphql-schema/schema.graphqls` and `target/graphql-schema/introspection.json`. Configure
`<outputDirectory>` inside the execution to change the output directory, or set
`micronaut.graphql.tools.schema.export.output.directory`. Set
`micronaut.graphql.tools.schema.export.skip=true` to skip the export. By default, the goal uses the active Maven JDK toolchain,
then falls back to the JVM running Maven. Set `micronaut.graphql.tools.schema.export.java.executable` to select a Java
executable when a compiler-local toolchain chooses a different JDK.

## Responsibility

- `GenerateMojo`: `@Mojo(name = "generate", defaultPhase = GENERATE_SOURCES, threadSafe = true)`. Every component of `Options` is a
  parameter of the same name and default, and its value is the string form of the option (`Options.fromMap`). `schemaDirectory`
  (default `src/main/resources/graphql`), `operationDirectories` (client mode: the directories of the operation documents, which may be
  outside the project; default the schema directory), `publishTypeMappings` (default `true`; `false` writes no mappings file or version stamp, so a client of that execution needs `modelPackages(...)`, and adds
  no resource root unless `generateBindingIndex` is enabled, in which case only its manifest is added; disable it for all but one execution that publishes mappings), `outputDirectory` (default
  `target/generated-sources/graphql-tools`) and `skip` belong to the plugin. The property of a parameter is the dotted lowercase name under `micronaut.graphql.tools.codegen.`, for example
  `micronaut.graphql.tools.codegen.package.name`. A list or a map has no property.
- The generated files are written under `<outputDirectory>/<language>` (`java`, `kotlin` or `groovy`) and that directory is added
  with `project.addCompileSourceRoot`. GMavenPlus lists it in `sources` (the guide shows it). Kotlin output through Maven is not supported on the 2.x line.
- Type mappings of dependencies: `MavenDependencies` resolves compile-scope artifacts and uses the generated resource root registered
  by a producer in the same Maven reactor while that root has a mapping file. Maven only exposes an uncompiled reactor module's artifact
  after it reaches `compile`, while this goal runs at `generate-sources`; the registered root makes generated mappings available before
  then. Run `mvn clean` after removing a mapping because Maven's resources goal can leave a stale copy in `target/classes`. With
  `typeMappingsFromDependencies` off the generator reads none of
  them. The mappings file of the module is written to
  `<outputDirectory>/resources` (a file of the manifest), together with the version stamp `META-INF/micronaut-graphql-tools/codegen.properties` (the generator version and a `packages` line) and that directory is added with `project.addResource`. When several executions publish, each writes the union of its packages and those of the stamps that the executions before it registered on the project (`CodegenStamps`). When it registers its root it adds the stamp to the excludes of the resource roots of the executions before it, so the last stamp is the only one that the resources goal copies, whatever its timestamp strategy. It fails when one of them has another version. The packages of the earlier stamps are part of the fingerprint. Server mode with `generateBindingIndex` also writes its expected candidate manifest there under
  `META-INF/micronaut-graphql-tools/binding-index/<resolver-package path>/binding-index.expected`, where `/` replaces `.` in the effective resolver package. The manifest remains publishable when `publishTypeMappings` is false, using a resource include for only that file pattern.
- The fingerprint of a run also holds the path of each dependency on the class path and the bytes of its mappings file (none when the
  option is off), so a dependency whose mappings change regenerates and one whose other content changes does not.
- `ExportSchemaMojo`: `@Mojo(name = "export-schema", defaultPhase = PROCESS_CLASSES, requiresDependencyResolution = RUNTIME)`. It starts a
  separate JVM with the project's runtime class path so Micronaut discovers the same compiled beans and runtime dependencies as the
  application, then writes both schema documents. `skip`, `outputDirectory` and `javaExecutable` are its parameters. The executable
  override takes precedence over the active Maven JDK toolchain, which takes precedence over the JVM running Maven.
- `DownloadSchemaMojo`: `@Mojo(name = "download-schema", requiresOnline = true, threadSafe = true)`, with no default phase. It builds a
  `SchemaDownloadRequest` of `codegen` from `endpoint`, `headers`, `connectTimeout` and `readTimeout` (ISO-8601 durations, because Plexus has no
  `Duration` converter) and `maxResponseBytes` (a string of digits like the durations, so that a bad value fails with a message of its own), calls `SchemaDownload.download` and writes `outputFile` only when the text differs. A failure is a
  `MojoExecutionException` with the reason, no header value of four or more characters and no path of the endpoint (it names the endpoint as its origin followed by `(path not shown)`); when the request carries a secret (a header
  value of four or more characters, a query, or a path segment of eight or more characters) the message leaves the body of the answer out and names its status and, when it is a common one, its content type, and leaves the messages of the GraphQL errors out and counts them;
  `skip` skips the goal.
- Client mode: the goal gives the generator the operation directories by label (`withOperationDirectories`; the label is the path of the
  directory relative to the project, so the diagnostic of two operations of one name shows `src/main/graphql/Books.graphql` and
  `../shared-operations/Books.graphql`), and the fingerprint also holds the path and content of each selected document. Two executions
  are two generation units, each with its own `outputDirectory` and so its own manifest.
- The schema files: selected by `SchemaFileSelector` of the code generator, so the globs follow the generator's rules (`[` and `]` are literal,
  `**/` also matches no directory) and the files come in the order of their relative path. The options are validated before the selection,
  so an invalid configuration fails even when no schema file matches.
- `GeneratedSources`: the incremental state. Maven has no up-to-date engine, so the manifest `.graphql-tools-generated` in the output
  directory holds the fingerprint of the run (schema paths and content, the canonical string form of the options, the version of
  the plugin and so of the generator) and the files it wrote. An unchanged run logs "up to date, skipped" and touches no file (the modification time of every generated source and of its class file stays, so the compiler has nothing to recompile); a changed input or a new version
  regenerates; a file that the manifest lists and the run no longer emits is deleted; a file is written only when its bytes differ.
- `META-INF/maven/plugin.xml`: written by hand (the plugin does not use `maven-plugin-plugin`), with `@version@` replaced by the
  build. `PluginDescriptorSpec` compares it with the `@Parameter` fields of the mojo and with the components of `Options`.

Not in this module: the generator (`graphql-tools-codegen`) and the Gradle plugin. Their option parity tests are `CodegenSpecSpec` and `GraphQLToolsPluginSpec`.

## Packages

Each package has a `package-info.java`. See the [API map](../CONTRIBUTING.md#api-map).

| Package | Audience | Holds |
| --- | --- | --- |
| `io.micronaut.graphql.tools.maven` | Build-tool surface | The goals `generate`, `verify`, `export-schema` and `download-schema` and their parameters are supported; the mojo classes `GenerateMojo`, `VerifyMojo`, `ExportSchemaMojo` and `DownloadSchemaMojo` are internals; the other types are package-private |

## Who uses it

A Maven build that generates sources from a schema or exports its bound runtime schema. The plugin is a build tool: an application does not depend on it.

## Public and internal

- The supported surface is the goals `graphql-tools:generate`, `graphql-tools:verify`, `graphql-tools:export-schema` and `graphql-tools:download-schema` and their
  parameters, as described on the Maven plugin page of the codegen guide. `GenerateMojo`, `VerifyMojo`, `ExportSchemaMojo` and `DownloadSchemaMojo` are
  build-tool internals, not frozen for 1.0; `api/micronaut-graphql-tools-maven-plugin.api` lists them as they are (`apiCheck`).
- The Maven API (`maven-plugin-api`, `maven-core`, the annotations) is compile-only: the running Maven provides it, so the published
  POM names only `graphql-tools-codegen`. The plugin is compiled against Maven 3.9.11 and runs on Maven 3.9 and later.

## Relation to other modules

- Depends on `graphql-tools-codegen` (`implementation`). The generator, graphql-java, the JavaPoet fork and KotlinPoet are in the
  class loader of the plugin, never on an application's class path.
- It is published with the other library modules and managed by `graphql-tools-bom`.

## Build and test

Run from the repository root:

```
./gradlew :micronaut-graphql-tools-maven-plugin:check
./gradlew :test-suite-build:buildToolsTest --tests '*MavenPluginSampleTest' --tests '*MavenPluginClientSampleTest' --tests '*MavenSchemaExportSampleTest' --tests '*MavenReactorMappingsSampleTest' --tests '*MavenPluginDownloadSampleTest'
```

The first command compiles with `--release 17`, so it also runs on JDK 17. `GenerateMojoSpec` binds a pom `<configuration>` to the mojo
with the Maven plugin testing harness (so it reads the hand-written `plugin.xml`) and asserts the options, the defaults and the source
root of each language; `DownloadSchemaMojoSpec` runs the goal against a local endpoint (headers, timeouts, the limit of the response, skip, failures, the descriptor); `ExportSchemaMojoSpec` checks skip behavior, toolchain selection, failure cleanup and descriptor metadata; the schema export sample checks default output binding; `IncrementalRunSpec` and `GeneratedSourcesSpec` cover the skip, the regeneration and the
deletion of a stale file, and `SchemaFileSelectorSpec` of the code generator covers the file selection; `PluginDescriptorSpec` is the parity of the descriptor. `GenerateMojoSpec` also covers the dependency mappings (a jar of the compile class path, the option off, the project's own classes left out) and the
resource root, and `MavenReactorMappingsSampleTest` uses a multi-module Maven build to verify reactor mappings at `generate-sources`, hand-authored mappings, compilation and mapping removal after `clean`. The second command needs `mvn` and the network: it
builds the samples `maven-plugin-java` and `maven-plugin-groovy` of `test-suite-build` with the published plugin;
the Java sample compiles the enum, the records, the sealed interfaces and the name constants that the goal generated from a small schema of two files
(`JavaMavenPluginSampleTest` asserts the generated sources and classes, and that a type that leaves the schema leaves no stale record); the Groovy sample compiles a placed source file until its emitter exists. `ClientModeMojoSpec` covers client mode with the harness (split schema, documents in a directory beside the
project, the include and exclude rules, one diagnostic for two operations of one name, the same output for any order, the incremental run and
`publishTypeMappings`), and `MavenPluginClientSampleTest` builds the sample `maven-plugin-client` (two executions, one for each client) with the real `mvn`.
