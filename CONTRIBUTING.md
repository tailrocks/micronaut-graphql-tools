# Contributing Code or Documentation to Micronaut GraphQL Tools

This is not an official Micronaut module yet. It lives in `tailrocks/micronaut-graphql-tools` and is intended for later contribution to the Micronaut Foundation.

Contributions are accepted under the [Developer Certificate of Origin (DCO)](https://developercertificate.org/). Sign off each commit with `git commit -s`, which adds a `Signed-off-by` line to the commit message. Commits without a `Signed-off-by` line cannot be accepted.

## Finding Issues to Work on

Open issues are listed at [tailrocks/micronaut-graphql-tools/issues](https://github.com/tailrocks/micronaut-graphql-tools/issues). Look for issues labelled [help wanted](https://github.com/tailrocks/micronaut-graphql-tools/issues?q=is%3Aopen+is%3Aissue+label%3A%22help+wanted%22) or [good first issue](https://github.com/tailrocks/micronaut-graphql-tools/issues?q=is%3Aopen+is%3Aissue+label%3A%22good+first+issue%22).

## JDK Setup

Micronaut GraphQL Tools builds on JDK 25 (Micronaut 5 is compiled to Java 25 bytecode, so the library modules and every consumer need it); native tests need Oracle GraalVM 25. The library compiles to Java 25 bytecode (`javaVersion` of micronaut-build, set in `buildSrc`).

The tools are pinned in `mise.toml` and installed with [mise](https://mise.jdx.dev): run `mise install` in the project directory. It installs Oracle GraalVM 25 (the build JDK, and `native-image` for the native tests) and `jactionlint` (a fork of actionlint that lints the workflows and composite actions: run `jactionlint` in the project directory; CI runs the same command in the `actionlint` job, with the default profile, which adds the security rules). It is pinned in `mise.toml`; the [jactionlint documentation](https://jactionlint.jdx.dev) lists the other install methods. To build on another JDK line, select an overlay with `MISE_ENV`, for example `export MISE_ENV=jdk25` and then `mise install` (or one command at a time: `MISE_ENV=jdk25 mise exec -- ./gradlew build`; `mise install` alone does not activate the tools, so keep `MISE_ENV` set, or use `mise exec`, when you run Gradle) (`jdk25` and `jdk27` install Temurin; JDK 27 is for the canary only). Gradle is not installed by mise: use `./gradlew`.

## IDE Setup

Micronaut GraphQL Tools can be imported into IntelliJ IDEA by opening the project directory (or `settings.gradle.kts`).

## Modules

The module map and the purpose of each Gradle project are in the [Modules](README.md#modules) section of the README. Each module folder has a README with its responsibility, its public and internal parts, and its build and test commands. Read the README of a module before you change it.

## Running Tests

The tests do not need Docker. These are the commands CI runs (all in `.github/workflows/gradle.yml`, workflow `Java CI`):

- `./gradlew build` builds everything and runs every check and test on the default graphql-java leg (JDK 25).
- The one job of a pull request run that builds is `fast check` (CI, JDK 25): every source set of every module and suite compiles, the static checks of every module pass and the four fastest library modules (the core, the binding, the scalars and the Micrometer module) pass. Its Gradle command is the `Pull request run` row of the table in `AGENTS.md`. The jobs below run in the merge queue, a push and a manual run, not on a pull request (a pull request skips them and `required checks` accepts the skip); run the command of the matching table row for what you changed.
- `./gradlew build -PgraphqlJavaLeg=floor|ceiling` runs the same build on another graphql-java leg (`default` is the default; `latest` is for the canary). The versions of each role are in `gradle/libs.versions.toml`; the README explains the roles. `-PgraphqlJavaCompileLeg=default` compiles main code on the default leg while the tests run on the leg of `-PgraphqlJavaLeg` (the `graphql-java-compat` job).
- For regular JVM test tasks, a test that exceeds 5 minutes is named in a `TEST TIMEOUT: <task>: '<class> > <test>' ...` message and fails its task; the listener attempts to stop the worker when it catches a test still running, and a completed overrun fails the task with its name. Each regular test task has a 55-minute limit as a backstop, except `corpusMutation`, whose full run takes about an hour and has 90 minutes. The isolated `buildSrcTest` build uses Jupiter's default per-test timeout and the same 55-minute task limit; Jupiter reports its timeout there. `-PtestTimeoutSeconds=<n>` changes the per-test limit in both builds (the native tests have none). The slowest test of the default leg takes 36 seconds. The `build` job of CI stops after 75 minutes; a green leg takes 18 to 42 minutes depending on the leg and the runner load. The logic is in `buildSrc` (`graphql-tools-test-timeout`).
- `./gradlew :test-suite-java:nativeTest :test-suite-java:nativeSerdeTest :test-suite-serde:nativeTest :test-suite-kotlin:nativeTest :test-suite-kotlin:nativeSerdeTest :test-suite-codegen-java:nativeTest :test-suite-codegen-java-bean:nativeTest :test-suite-codegen-kotlin:nativeTest --no-parallel` runs the native image tests (the build runs tasks in parallel by default, and each native build needs about 5 GB) (Oracle GraalVM 25); add `-PgraphqlJavaLeg=ceiling` for another leg.
  In CI the `native` job builds all ten native images (the eight tasks above plus `:test-suite-java:nativeSerdeJdkTest` and `:test-suite-kotlin:nativeSerdeJdkTest`) on the default leg, split into three runners (shards `java`, `kotlin-serde` and `codegen`, each one image after another), and only the two Java ones (`nativeTest`, `nativeSerdeTest`) on the ceiling leg, and `native Groovy smoke` builds its images on the default leg only; the coverage table below names the default leg.
- `./gradlew :test-suite-build:buildToolsTest` builds the sample projects of `test-suite-build` with Gradle TestKit and Maven against the library published to `build/repo` (CI job `build tools`, leg `samples`, JDK 25 and `mvn`, needs the network; the Gradle plugin scenarios are the other leg, `plugin`, and `corpusKotlin`, below, has its own job). `build` and `check` do not run it.

`.github/workflows/gradle.yml` is the source of truth if this list and the workflow ever disagree.

Gradle build logic is written in the Kotlin DSL only: `*.gradle.kts` files, Kotlin precompiled script plugins in `buildSrc`, and `*.init.gradle.kts` files. Do not add or edit a Groovy DSL Gradle file (`*.gradle`), except to migrate it to the Kotlin DSL. The rule covers build scripts only; Groovy remains a test language (the Spock specs and the Groovy example suite). `python3 .github/scripts/check-gradle-dsl.py` fails when git tracks a `*.gradle` file; CI runs it in the `actionlint` job.

The binding corpus (#142) is a directory of data cases under `graphql-tools-processor/src/test/resources/corpus/`; its README says how to add and update a case (`./gradlew :micronaut-graphql-tools-processor:corpusUpdate`, and read the diff). It runs as part of `test` on the default graphql-java leg (about 70 s); CI runs it on JDK 25, and `-Pcorpus.skip=true` leaves it out, with `ClientCorpusSpec`, `ErrorReferenceSpec` and `DriftMutationSpec`; the floor and ceiling legs skip it with a message, because its verdicts do not depend on the leg. The post-compile parity run (`PostCompileCorpusSpec`, about 460 Java and Groovy units recompiled one by one) is its own task, `./gradlew :micronaut-graphql-tools-processor:postCompileCorpusTest`, part of `check` but not of `test`; the CI job `post-compile corpus` runs it on JDK 25, and the jobs that run `check` or `build` pass `-x :micronaut-graphql-tools-processor:postCompileCorpusTest`. The drift mutation tests (the SDL of the corpus changed, breaking and equivalent mutants, issue #89) run a sample as part of `test` and every mutant with `./gradlew :micronaut-graphql-tools-processor:corpusMutation` (about 30 minutes; the canary workflow runs it every night); the README of the corpus says how to narrow it. The Kotlin cases are a separate task, `./gradlew :micronaut-graphql-tools-processor:corpusKotlin`, not part of `check` or `build`: it runs one Gradle TestKit build (the Kotlin and KSP2 versions of the root build) that compiles every Kotlin case with the visitor on and off, and downloads the Kotlin and KSP Gradle plugins from the Gradle plugin portal and the processor from Maven Central, so it needs the network (about 1 minute with a warm Gradle home). The CI job `kotlin corpus` runs it on every pull request; the canary workflow runs it under kapt every night (`-Pcorpus.kotlin.processor=kapt`). The client visitor has a corpus of its own, `graphql-tools-processor/src/test/resources/client-corpus/` (#666): each case is a client interface in Java, Groovy and Kotlin, a client directory and the findings or the written metadata that the visitor must give; the Java and Groovy cases run as part of `test` on the default graphql-java leg (`ClientCorpusSpec`), the Kotlin cases in `corpusKotlin` (`KotlinClientCorpusSpec`, also under kapt), and `./gradlew :micronaut-graphql-tools-processor:clientCorpusUpdate` records the expected files of a new case from the Java run (its README has the details).

### Golden files of the code generator

The tests of `graphql-tools-codegen` compare generated files with the snapshots under `graphql-tools-codegen/src/test/resources/golden/<case>/`
and compile them in memory. After an intended change of the output, run `./gradlew :micronaut-graphql-tools-codegen:test -PupdateGolden`, review the diff of the snapshots and commit it.

### Architecture rules

`ArchitectureRulesSpec` (in `graphql-tools`, part of `check`, so it runs in the `check library` job and in the floor and ceiling legs of `build`; the default leg of `build` leaves the library tests to `check library`) reads the bytecode of the library and of every other published module that runs in an application (`graphql-tools-binding`, the client, security, upload, micrometer, opentelemetry, scalars and testing) with ArchUnit and fails the build, naming the class and the rule, when:

- a class reflects: a `Class` lookup of a user class, member or annotation (`forName`, `getMethod`, `getDeclaredMethod`, `getDeclaredAnnotation`, `getEnumConstants`, `newInstance` and the like), `setAccessible`, any `java.lang.reflect` type except `Modifier`, or anything of `java.lang.invoke`. Read user classes through the bean introspection or the compile-time metadata instead; reflection needs native-image configuration and is slower.
- a class depends on `com.fasterxml.jackson..` (#36). Use Micronaut Serialization.
- a public interface with at least one abstract method, in a public package, that is in the `customizer` package or is named `*Customizer`, `*Decorator`, `*Contributor`, `*Interceptor`, `*Mapper` or `*Hook`, does not start with `GraphQL`. The naming rule is that a type an application implements as an extension point carries the `GraphQL` prefix (`GraphQLSchemaCustomizer`, `GraphQLExceptionMapper`, `GraphQLFieldFetcherDecorator`); a value type, a data holder, a diagnostic or a marker interface keeps its short name (BC-43, BC-54). The exemptions are named: value types and data holders (`SchemaDirective`, `SchemaMappingDictionary`, `ArgumentValue`, `FieldDescriptor`), diagnostics (the read-only `MappingContext`, `InputMappingContext` and `TypeMappingContext`, reached through `SchemaBindingException#getMappingContext()`) and marker interfaces without a method (`QueryResolver`, `MutationResolver`, `SubscriptionResolver`, `TypeResolver`). The rule runs over every module that runs in an application, and the spec checks that the security module has such an interface.
- a public class, interface or enum declares a record-style accessor (BC-44, BC-52, BC-53): a method without parameters that returns a value must be named `getX`, `isX`, `toX` or `asX`. Only a record, the immutable data carrier, uses its component names. Enums follow the rule too (`BindingCode#getCode()`, `StandardScalar#getId()`), and so does the scalars module, which also keeps a stricter version of the rule in `ScalarsArchitectureSpec`.
- a public or protected member of a public class that is not `@Internal` names an `@Internal` type or a type of an `internal` package.
- a public class or interface of any published module (the modules of `settings.gradle.kts` except the test suites, the documentation examples and the BOM) declares a record-style accessor, a method without parameters that returns a value under a name other than `getX` or `isX`. A record, an enum, an annotation, a method that implements a method of a type outside the library, and the action methods listed in `ACCESSOR_RULE_EXEMPT` are exempt.

The processor, the code generator and the Gradle and Maven plugins run in the build, not in an application: they are out of the five shared rules, and the accessor rule alone covers them. A module keeps a rule of its own in a spec of its module (`UploadArchitectureSpec`: no `@ExecuteOn` on the route; `SecurityArchitectureSpec`: no use of the internal packages of the library and no thread-local request; `MicrometerArchitectureSpec` and `OpenTelemetryArchitectureSpec`: the two stay apart; `TesterArchitectureSpec`: no test framework; `ScalarsArchitectureSpec`: its stricter accessor rule).

A class that must still reflect goes in `REFLECTION_ALLOWLIST` of the spec, with the exact accesses it may make, the reason and the issue that removes it; any other reflective access in that class still fails. The list may only shrink: the spec fails when an allowed access no longer happens, so delete the entry in the change that removes the reflection. `GraphQLResolversRegistry` is the one entry today (#34). To check a rule, add a violating class to `graphql-tools/src/main/java` and run `./gradlew :micronaut-graphql-tools:test --tests '*ArchitectureRulesSpec'`; remove it afterwards.

The example applications are four separate Gradle projects:

| Suite | Language | Run the JVM tests | Run the native tests (Oracle GraalVM 25) |
| --- | --- | --- | --- |
| `test-suite-java` | Java (annotation processors) | `./gradlew :test-suite-java:test` | `./gradlew :test-suite-java:nativeTest` |
| `test-suite-java`, source set `serdeTest` | Java, the library client on Micronaut Serialization (the application of `test-suite-java`) | `./gradlew :test-suite-java:serdeTest` | `./gradlew :test-suite-java:nativeSerdeTest` |
| `test-suite-serde` | Java, Micronaut Serialization instead of Jackson databind | `./gradlew :test-suite-serde:test` | `./gradlew :test-suite-serde:nativeTest` |
| `test-suite-kotlin` | Kotlin 2.3 with KSP2 (Java and Kotlin target 25) | `./gradlew :test-suite-kotlin:test` | `./gradlew :test-suite-kotlin:nativeTest` |
| `test-suite-kotlin`, source set `serdeTest` | Kotlin, the library client on Micronaut Serialization (the application of `test-suite-kotlin`) | `./gradlew :test-suite-kotlin:serdeTest` | `./gradlew :test-suite-kotlin:nativeSerdeTest` |
| `test-suite-groovy` | Groovy (Spock) | `./gradlew :test-suite-groovy:test` | no native test: `./gradlew :test-suite-groovy:nativeSmokeTest` (see below) |
| `test-suite-groovy`, source set `serdeTest` | Groovy (Spock), the library client on Micronaut Serialization (the application of `test-suite-groovy`) | `./gradlew :test-suite-groovy:serdeTest` | no native test: the client smoke test of `./gradlew :test-suite-groovy:nativeSmokeTest` |

Each native test takes about 5 to 7 minutes and 5 GB of memory: run them one after another.

Two build settings of the suites come from past failures. The suites build their native images with `-H:+SharedArenaSupport`: Netty 4.2 on Java 25 releases direct buffers through a shared arena, and without the flag the event-loop thread that releases a buffer fails and never terminates (`EventLoopShutdownTest` in `test-suite-java` and `test-suite-kotlin` checks it). `gradle.properties` sets `ksp.incremental=false`: an incremental KSP run (a source file added since the last run) dropped the `BeanIntrospectionReference` entries of introspections generated for classes of another module, so `ExternalModelTest` failed until a clean build, and the build cache could restore that output (`IntrospectionEntriesTest` in `test-suite-kotlin` checks it).

#### Native coverage

`nativeTest` runs every JUnit 5 test of the suite as a native binary (and `:test-suite-java:nativeSerdeTest` and `:test-suite-kotlin:nativeSerdeTest` the tests of their `serdeTest` source sets), so the table below is the list of feature categories that must keep a test in the Java and Kotlin suites (the Groovy example has the native smoke test). A category that runs a TCK scenario names it: the scenario is written once and `example.tck.GraphQLToolsTckTest` runs it in both suites, so the native run covers what the JVM run covers. `checkNativeCoverage` (part of `check`) fails when a row names a test class that is missing from a suite it lists, or a scenario that `scenarios.txt` does not list (a class may be in `src/test` or in `src/serdeTest`). Add a row when you add a feature category, and keep the table in step with the native page of the guide.

<!-- native-coverage:begin -->
| Category | Test class | TCK scenario | Suites |
| --- | --- | --- | --- |
| Inputs | `example.tck.GraphQLToolsTckTest` | `arguments`, `input-errors` | Java, Kotlin |
| Enums | `example.enums.EnumValuesTest` | `enums` | Java, Kotlin |
| Interfaces and unions | `example.tck.GraphQLToolsTckTest` | `abstract-types, dictionary-customizers, dictionary-java-interface, interface-accessors, interface-field-resolver, interface-inheritance` | Java, Kotlin |
| Standard scalar mappings | `example.scalars.ScalarsTest` | | Java, Kotlin |
| Custom scalar mappings | `example.tck.GraphQLToolsTckTest` | `scalar-mappings`, `scalar-mappings-renamed` | Java, Kotlin |
| Subscription | `example.tck.WebSocketTest` | `websocket` | Java, Kotlin |
| Declarative subscription methods (Publisher, Flux, Flow) | `example.client.DeclarativeSubscriptionTest` | | Java, Kotlin |
| Inherited resolver contracts | `example.contracts.InheritedContractTest` | | Java, Kotlin |
| Directives | `example.directives.DirectiveWiringTest` | | Java, Kotlin |
| Error handling | `example.tck.GraphQLToolsTckTest` | `errors`, `error-mapping`, `error-handling`, `error-details`, `errors-customizer-request` | Java, Kotlin |
| Binding manifest and strict-mode `Object` method detection | `example.manifest.BindingManifestTest` | | Java, Kotlin |
| Schema discovery by index | `example.discovery.SchemaDiscoveryTest` | | Java, Kotlin |
| Execution thread (not an event-loop thread) | `example.tck.EventLoopMarkerTest` | `execution-thread`, `execution-thread-none` | Java, Kotlin |
| Context propagation | `example.tck.GraphQLToolsTckTest` | `per-execution-context`, `async-context` | Java, Kotlin |
| Resolver parameters, context values | `example.tck.ResolverParametersTest` | `resolver-parameters` | Java, Kotlin |
| Async returns | `example.tck.GraphQLToolsTckTest` | `return-types` | Java, Kotlin |
| DataLoader batch timing | `example.observability.ObservabilityTest` | | Java, Kotlin |
| Kotlin `suspend` | `example.suspend.SuspendTest` | | Kotlin |
| Client, declarative | `example.client.DeclarativeClientTest` | | Java, Kotlin |
| Client, service id | `example.client.ServiceClientTest` | | Java, Kotlin |
| Client, low level | `example.client.LowLevelClientTest` | | Java, Kotlin |
| Client, per-call deadline | `example.client.TimeoutClientTest` | | Java, Kotlin |
| Client, generator version check | `example.client.GeneratorVersionTest` | | Java, Kotlin |
| Client, WebSocket pending-result bound | `example.client.SubscriptionClientTest` | | Java, Kotlin |
| Shared DataLoader cache | `example.tck.SharedDataLoaderTest` | `shared-data-loader` | Java, Kotlin |
| Field timeouts | `example.tck.GraphQLToolsTckTest` | `field-timeout` | Java, Kotlin |
| Protection extension points (complexity calculator, measurement listener) | `example.protection.ProtectionExtensionsTest` | | Java, Kotlin |
| Persisted queries | `example.persistedqueries.PersistedQueriesTest` | | Java, Kotlin |
<!-- native-coverage:end -->

The three schemas (`src/main/resources/schema.graphqls`) are copies; `./gradlew :test-suite-java:checkSuiteSchemaParity` (part of `check`) fails when they differ.

Groovy has no native test, because Spock cannot run natively: its extensions are loaded reflectively and it ships no native metadata. The Groovy application is smoke-tested natively instead. `./gradlew :test-suite-groovy:nativeSmokeTest` (Oracle GraalVM 25, about 5 minutes and 5 GB) builds the native executable with `:test-suite-groovy:nativeCompile`, starts it on a free port, posts the queries of the Java and Kotlin smoke tests to `/graphql` (`src/nativeSmoke/groovy/NativeSmoke.groovy`), asserts the response bodies, runs the client smoke test against it and stops the process; add `-PgraphqlJavaLeg=ceiling` for another leg. The client smoke test is a second native executable, `:test-suite-groovy:nativeClientSmokeCompile` (about 5 GB again, built after the first): the source set `clientSmoke` (`src/clientSmoke/groovy/example/smoke`) runs the query, mutation, union, error and scalar cases of the client tests of `serdeTest` on the declarative clients of that source set and on the low-level client, against the address that `NativeSmoke.groovy` passes. It needs the Micronaut Serialization stack, which cannot share a class path with the Jackson databind stack of the application, so it is not part of the application's executable. Groovy 4.0.x ships no GraalVM metadata, so the suite keeps hand-written runtime metadata in `test-suite-groovy/src/main/resources/META-INF/native-image`: the `invokedynamic` call sites are off, the example code is `@CompileStatic`, and SAM arguments are Java lambdas (a closure passed as a SAM type is coerced at run time, which the image cannot do). `generateClosureReflectConfig` in `test-suite-groovy/build.gradle.kts` generates the separate classpath resource `META-INF/native-image/example/test-suite-groovy-closures/reflect-config.json` from compiled closure classes. Renaming a holder class or method regenerates its entry; do not edit the generated resource by hand. The Spock suite itself runs on the JVM only.

In `src/test/groovy`, Spock classes are `*Spec`, with no exemption. The Groovy `serdeTest` source set intentionally keeps matching `*Test` names across languages, so the checker leaves those classes alone. Java and Kotlin test methods across test source sets use short sentences, never `testX` (the Kotlin fixtures of the shared TCK scenarios are excepted, because their names are GraphQL field names). `python3 .github/scripts/check-test-names.py` checks both rules (the `actionlint` job runs it); `--rename` applies the known Java and Groovy renames.

Responses keep their null fields (#45): `example.nullfields` sends raw HTTP requests and checks that `null` values keep their keys, under each JSON configuration. The default stack (Jackson databind, with and without `jackson.serialization-inclusion=NON_NULL`) runs in `test`, so `nativeTest` runs it too. Micronaut Serialization (`micronaut-serde-jackson`, with the default inclusion, `NON_NULL` and `ALWAYS` set through `micronaut.serde.serialization.inclusion`) runs in the `test-suite-serde` module, `./gradlew :test-suite-serde:test` (part of `check`), because `micronaut-serde-jackson` makes its `JsonMapper` win and the two stacks cannot share a classpath. `./gradlew :test-suite-serde:nativeTest` runs the same classes as a native binary (the `native` CI job runs it). The guard test `usesTheExpectedJsonStack` asserts the mapper class in both modules.

### The execution-behaviour TCK

`test-suite-tck` holds the execution behaviour the library promises (argument binding, enums, null handling, return types, errors and `data: null`, error mapping through a `DataFetcherExceptionHandler`, abstract types, DataLoaders, bean scopes, introspection, variables, aliases, fragments) as scenarios that are written once and run in all three suites: `example.tck.GraphQLToolsTckTest` in `test-suite-java` and `test-suite-kotlin` (JUnit 5, also under `nativeTest`) and `example.tck.GraphQLToolsTckSpec` in `test-suite-groovy` (Spock, JVM only). `./gradlew :test-suite-tck:test` checks the scenario files themselves (listed, complete, well-formed JSON) without a suite; the three suites run the scenarios: `./gradlew :test-suite-java:test --tests 'example.tck.*'` (and the same for Kotlin and Groovy). The TCK starts one application per scenario; the first scenario of a JVM carries about 4.7 seconds of warm-up, and the later scenarios take about 0.1 to 0.4 seconds each.

A scenario is a directory under `test-suite-tck/src/main/resources/tck/`:

| File | Content |
| --- | --- |
| `schema.graphqls` | `extend type Query` (and `extend type Mutation`) with the fields of the scenario, plus its own types. Every suite serves its example schema and merges this file into it, so the type names must not clash with the example's (`Book`, `User`, `Error`, ...). |
| `config.properties` | Optional: Micronaut properties for the application of this scenario (for example `micronaut.graphql.tools.checks.unmapped-input-property=ignore`). |
| `cases.txt` | The cases, one name per line, run in this order against one application: state (a counter, a DataLoader's statistics) carries over from case to case. |
| `<case>.graphql` | The operation document, sent as a raw HTTP POST to `/graphql`. |
| `<case>.variables.json` | Optional: the variables. |
| `<case>.operation` | Optional: the `operationName`. |
| `<case>.expected.json` | The complete response body: `data`, `errors` with `message`, `locations`, `path` and `extensions`. Objects are compared by key, arrays by position, numbers by value. The string `"@any"` matches any string: use it for the message of an error whose wording is graphql-java's and changes between its versions, never for the data. |

To add a scenario:

1. Create the directory with the files above and list its id in `tck/scenarios.txt`. `./gradlew :test-suite-tck:test` fails on a missing, unlisted or malformed file.
2. In each suite add the fixtures (resolvers, types, loaders) in `src/test/{java,kotlin,groovy}/example/tck/<Scenario>Scenario.*`. Every fixture bean carries `@Requires(property = "tck.scenario", value = "<id>")`, so that only the scenario that runs has resolvers; classes of unions and interfaces are mapped by a `TckTypeMappings` bean with the same condition. Names stay unique across scenarios, because the fixtures of all scenarios are on one classpath.
3. Run the three suites. A scenario without fixtures in a suite fails there when the application starts. A suite that cannot have the fixtures lists the id and a reason in `src/test/resources/tck-exemptions.txt` (`<id> <reason>`); the list only shrinks: the meta-test `exemptionsAreCurrent` fails on an id that is no scenario, and on one whose scenario passes. No suite has an exemption today.

The shared fixtures register their DataLoaders as `BatchLoader` beans: the library creates the registry of each execution, and a `DataLoaderRegistry` bean fails the startup.

An ordinary TCK case sends one operation as an HTTP POST and checks its response. Among the catalog's scenario ids are `http-access`, `http`, `http-conformance`, `websocket`, `per-execution-context`, and `async-context`. The `websocket` entry's `on-event-loop.graphql` query is sent as an HTTP POST, with `graphql.graphql-ws.enabled=true` in its `config.properties`.

The actual WebSocket checks (`graphql-transport-ws` and the Apollo `graphql-ws` protocol) run separately through `WebSocketTck`. Java and Kotlin run them from `example.tck.WebSocketTest`, and Groovy runs them from `example.tck.WebSocketSpec`. Each protocol check starts its own application.

Multi-event subscription and schema-discovery assertions need fixtures suited to those checks. Keep their Groovy specs until equivalent coverage exists.

### Groovy spec migration

The M7 migration in #54 covers behaviour specs in `graphql-tools`, `graphql-tools-binding`, and `graphql-tools-scalars` that assert schema binding at startup or GraphQL execution. Startup failures move to the binding corpus, and execution behaviour moves to shared TCK scenarios. `test-suite-groovy` remains the Groovy target for those scenarios. Groovy specs in the client, code generator, Gradle and Maven plugins, and build-tool samples test separate APIs and build integrations, so they are outside this migration.

These module-specific and test-infrastructure specs stay in Groovy:

| Module or area | Spec area | Why it stays in Groovy |
| --- | --- | --- |
| `graphql-tools-micrometer` | Meter registry, metrics and instrumentation | Tests the module's Micronaut bean wiring and meter registration. |
| `graphql-tools-opentelemetry` | Tracing, HTTP parent spans and adapter beans | Tests module-specific HTTP, tracing and bean integration contracts. |
| `graphql-tools-security` | Security options, role expressions and WebSocket authentication | Tests the module's HTTP and WebSocket authorization integration contracts. |
| `graphql-tools-upload` | Multipart upload binding | Tests the module's multipart request integration contract. |
| `graphql-tools-testing` | GraphQL tester helpers and the core test context | Tests APIs used by tests and the lifecycle of their application fixtures. |
| `graphql-tools-client-testing` | Stub server, replies, recorded requests, fixtures, wire assertions and the JUnit 5 extension | Tests a JDK HTTP server and real sockets, with threads, latches and a lifecycle that the example suites do not exercise. |
| `graphql-tools-processor` corpus | Corpus parsing, execution, drift and parity runners | Tests the corpus and compiler harnesses that drive cases. |
| `graphql-tools-processor` visitor | Visitor registration, diagnostics and generated metadata | Tests compile-time processor contracts and fixture output. |
| `graphql-tools-binding` | Unit-level binding rules, findings and renderers | Tests binder algorithms and output formats directly. Binding-failure behaviour is covered by #813. |
| Architecture | Architecture, Checkstyle and public-API rules across modules | Enforces project structure and API boundaries. |
| Documentation | Documentation coverage, package docs and module readmes | Checks documentation content and links. |
| `graphql-tools` `internal/*` | Internal model, check, resolver, input, error, protection and wiring helpers | Tests implementation units outside the supported public contract. `GraphQLSpecifiedDirectivesSpec` tests internal wiring and remains in Groovy. |
| Configuration | Runtime and processor option namespaces | Checks the boundary between runtime configuration and processor options. |
| Manifest | Manifest format, rendering and endpoint output | Checks the generated metadata format and endpoint contract. |
| `graphql-tools` HTTP response helper | `graphql-tools/src/test/groovy/io/micronaut/graphql/tools/internal/http/GraphQLHttpResponsesSpec.groovy` | Checks `Accept` negotiation, `Vary: Accept`, 406 responses, the status rule for `application/graphql-response+json`, and whether `data: null` counts as present. It tests the HTTP helper directly and remains in Groovy alongside the separate TCK transport scenarios. |

The other behaviour specs map to the migration issues by area. Classify a spec outside a named source directory by the behaviour its assertions cover. Each area PR must list its current source specs, replacement cases and before and after test counts.

| Issue | Groovy spec area |
| --- | --- |
| #805 | Root resolver and root mapping |
| #806 | Type resolvers, inherited and introduced types, coordinates and markers |
| #807 | Type mapping, type classes, return types, extensions and model shapes, including `graphql-tools/src/test/groovy/io/micronaut/graphql/tools/mapping/model/ModelShapesSpec.groovy` |
| #808 | Input mapping |
| #809 | Interface and abstract types, precedence and type dictionaries, including dictionary and unreachable-type checks in the core module |
| #810 | Scalar mapping and scalar-module behaviour |
| #811 | Execution, selection, scope, errors and wiring, including schema discovery and initialization |
| #812 | Customizers, ignore rules and WebSocket behaviour |
| #813 | Binding failures in the core module and binding-module behaviour; unit-level binding specs stay in the table above |

In `graphql-tools/src/test/groovy/io/micronaut/graphql/tools/`, `SchemaDiscoverySpec.groovy`, `SchemaDefinitionNotProvidedSpec.groovy`, `EagerInitSpec.groovy`, and `InitializationSpec.groovy` map to #811's wiring area. `DeepTypeChainSpec.groovy` maps to #807's type mapping area. `StrictModeSpec.groovy`, `UnreachableTypesSpec.groovy`, `DictionaryValidatorSpec.groovy`, and `SchemaMappingDictionarySpec.groovy` map to #809's type and dictionary area.

In that same directory, `AggregatedFindingsSpec.groovy`, `BindingFailuresSpec.groovy`, `BindingVisitOrderSpec.groovy`, `CheckSeveritySpec.groovy`, and `ErrorCodesSpec.groovy` map to #813's binding-failure cases. `GraphQLSpecifiedDirectivesSpec.groovy` tests the internal wiring helper listed above and remains in Groovy.

PR #802 removed the original `FieldRenameSpec` and added rename cases to the binding corpus. The three language suites retain their rename examples. The Groovy class is `RenameSpec`, with Java and Kotlin counterparts. The corpus runner work in #804 is completed and on 2.0.x, so the area migrations no longer depend on it. Do not use historical issue counts as the current inventory.

## Dependencies

Dependencies come from the Micronaut version catalog (`mn.*`) first; `gradle/libs.versions.toml` only holds what Micronaut does not manage; overrides need a recorded reason.

- A dependency that Micronaut's BOMs manage is declared without a version, or through the generated `mn`, `mnGraphql` and `mnTest` catalogs. `logback` and JUnit come from the Micronaut platform BOM (`libs.micronaut.platform`) in the tests and the benchmarks.
- The `micronaut`, `micronaut-platform` and `micronaut-test` entries of `gradle/libs.versions.toml` are inputs of micronaut-build and the Micronaut Gradle plugin, not dependency pins.
- An override of a managed version (the Groovy version of `gradle/libs.versions.toml` is the Groovy 5 version of the core BOM, and `.github/scripts/versions-audit.sh` compares the two) needs a comment with its reason next to it and an exception in `.github/scripts/versions-audit.sh`.

## Building Documentation

The documentation sources are located at `src/main/docs/guide`.

To build the guide and the Javadocs, run `./gradlew docs`, then open `build/docs/index.html`. To build only the guide, run `./gradlew publishGuide` (or `./gradlew pG`); the result is in `build/docs/guide/index.html`. Nothing is published. The `docs (Java 25)` CI job runs `./gradlew docs` on every pull request and uploads `build/docs` as the `guide` workflow artifact.

### Adding a code example

Every code example in the guide is compiled code in all three languages. The quickstart examples live in the `docs-examples-java`, `docs-examples-kotlin` and `docs-examples-groovy` modules (`project-base="docs-examples"`), apart from the behavioural tests of the `test-suite-*` modules; the suites keep their names, and a module that holds guide examples is named `docs-examples-<language>`. A page includes it with the `snippet::` macro:

```
snippet::example.graphql.query.AllBooksQuery[project-base="test-suite", source="main", tags="resolver", indent="0"]
```

The macro looks for the class in `test-suite-java`, `test-suite-kotlin` and `test-suite-groovy` (`project-base` names them), under `src/main` (`source="main"`, use the default `test` for specs), and renders one tab per language. To add an example:

1. Add the class, with the same fully qualified name, to all three suites.
2. Wrap the lines to show in `// tag::name[]` and `// end::name[]` comment lines, with the same tag name in all three files.
3. Include it with `snippet::<fully qualified class name>[project-base="test-suite", source="main", tags="name", indent="0"]`.

A missing file or tag does not fail `./gradlew docs`: the macro prints a warning (`NO FILE FOUND`, `tag ... not found in include file`) and renders the tab without it; an unclosed tag logs `detected unclosed tag` or `mismatched end tag`, an unclosed block logs `unterminated ... block`. The CI job fails when the log contains one of these warnings, so check the log when you run `./gradlew docs` locally.

### Documentation coverage checks

`DocsCoverageSpec` (in the `graphql-tools` module, so `./gradlew :micronaut-graphql-tools:test` and `check` run it) fails when the documentation has a gap:

- Every configuration key under `micronaut.graphql.tools` (read from the generated configuration metadata of every published module) is named in the guide or in `README.md`, as the full dotted key, for example `micronaut.graphql.tools.eager-init`. A key under a wildcard is named with the `*`, for example `micronaut.graphql.tools.scalars.*.enabled`.
- Every public exception in `io.micronaut.graphql.tools.exceptions` and every public annotation in `io.micronaut.graphql.tools.annotation` is named in the guide or in `README.md`. The failure message names the item and the page to edit.
- Every `snippet::` in the guide (except those with an explicit `project=`) has its `.java`, `.kt` and `.groovy` file in the three suites, with every tag named by the macro.

`ErrorReferenceSpec` (same module) compares the two code tables of `src/main/docs/guide/exceptions.adoc` (the parts between `// begin generated` and `// end generated`) with the `BindingCode` enum: the code, its kind, the compile-time flag and `summary()`, in the order of the enum. After you add or change a code, write the tables with `UPDATE_ERROR_REFERENCE=true ./gradlew :micronaut-graphql-tools:test --tests '*ErrorReferenceSpec' --rerun`, and commit the page. Without the variable the spec fails on a difference and changes nothing. Write the text around the tables by hand.

`ProcessorOptionsDocsSpec` (in the `graphql-tools-processor` module) fails when a compile-time processor option is not named in `src/main/docs/guide/compileTime/options.adoc`. Its allowlist is `graphql-tools-processor/src/test/resources/docs-coverage-allowlist.txt`, with the same rules.

A deliberate gap goes into `graphql-tools/src/test/resources/docs-coverage-allowlist.txt` with a reason and a tracker issue number. The list may only shrink: the spec fails on an entry whose item is documented now or no longer exists. A new key, exception or annotation needs documentation in the same pull request.

## Working on the code base

To get a local development version of Micronaut GraphQL Tools working, first run the `publishToMavenLocal` task. This publishes to your local Maven repository only; nothing is published anywhere else.

```
./gradlew pTML
```

You can then reference the version specified with `projectVersion` in `gradle.properties` in a test project's build file or `pom.xml`. If you use Gradle, add the `mavenLocal` repository (Maven automatically does this):

```
repositories {
    mavenLocal()
    mavenCentral()
}
```

## Design notes

Design documents for work that is not built yet live in `docs/design`. [`code-generator.md`](docs/design/code-generator.md) describes the schema-to-code generator: the IR, the options model, the emitter strategy with its measurements, determinism, the placement of name constants and the client mode.

## API map

This section tells you which package holds what, which packages you may import from, and which ones are implementation. Every Java package of the library modules has a `package-info.java` that says the same thing in the Javadoc, and the build checks that each of them exists.

### The rules

* A package has one responsibility. A package with more than 15 types is a smell: the build lists the ones that are over the limit, each with a reason, and a package that is no longer over the limit leaves the list.
* The public API is what you import from application code: the annotations, the customizer, mapping and directive interfaces and mapping contexts, the context contributor interface and the request view it receives, the configuration class, `ArgumentValue`, `BindingManifest`, `BindingCode`, the experimental generated binding SPI, and the one exception, `SchemaBindingException`. The table below lists where each one is. Everything else is implementation and can change in any release.
* Implementation is marked in two ways. A type is annotated `@Internal` (`io.micronaut.core.annotation.Internal`, the same marker Micronaut uses), and a package of implementation types carries the `internal` segment in its name and an `@Internal` on the package in its `package-info.java`. Micronaut itself follows this convention.
* A public type never lives in an `internal` package, and an internal type belongs in an `internal` package. The code follows both halves; see [Planned layout](#planned-layout) for what is still to be split.
* If a package holds both, the Javadoc of its `package-info.java` says so, and an `@Internal` type is not API even when it is `public`.

### Which package do I import from?

| I want to | Import from |
| --- | --- |
| Mark a resolver class, a method, a parameter, an input class, or list model classes without an annotation | `io.micronaut.graphql.tools.annotation` |
| Declare a resolver contract that fixes the root operation type or the source type | `io.micronaut.graphql.tools.resolver` (`QueryResolver`, `MutationResolver`, `SubscriptionResolver`, `TypeResolver<T>`) |
| Catch a startup failure | `io.micronaut.graphql.tools.exceptions` (`SchemaBindingException`; match on its code) |
| Read an error code | `io.micronaut.graphql.tools.binding` (`BindingCode`) |
| Change a setting in code | `io.micronaut.graphql.tools.config` (`GraphQLToolsConfiguration`) |
| Change the `GraphQL` builder, the schema, the runtime wiring or the type registry, or the final list of errors | `io.micronaut.graphql.tools.customizer` (the `*Customizer` interfaces) |
| Turn an exception of a resolver into an error with a message and extensions | `io.micronaut.graphql.tools.error` (`GraphQLExceptionMapper`) |
| Map a custom scalar, or a union member to a Java type | `io.micronaut.graphql.tools.mapping` (`GraphQLScalarMapping`, `SchemaMappingDictionary`) |
| Use the standard scalars (`java.time`, JSON, extended scalars) | `io.micronaut.graphql.tools.scalars` (`StandardScalar`; the module `graphql-tools-scalars`) |
| Name the request metrics and tags of the Micrometer module | `io.micronaut.graphql.tools.micrometer` (`GraphQLMetrics`; the module `graphql-tools-micrometer`) |
| Name the `Upload` scalar and the error code of an invalid multipart request | `io.micronaut.graphql.tools.upload` (`GraphQLUpload`; the module `graphql-tools-upload`) |
| Name the context key of the authentication, the error codes of a secured field, and see the root fields of an operation | `io.micronaut.graphql.tools.security` (`GraphQLSecurity`, `GraphQLRootFieldsHook`; the module `graphql-tools-security`) |
| Describe a call to a GraphQL server and read its response or its failure | `io.micronaut.graphql.tools.client` (`GraphQLRequest`, `GraphQLResponse`, `GraphQLError`) and `io.micronaut.graphql.tools.client.exceptions` (`GraphQLClientException`, `GraphQLErrorsException`, `GraphQLTransportException`; the module `graphql-tools-client`) |
| Time the calls of a client, or read the headers of its HTTP responses | `io.micronaut.graphql.tools.client.observer` (`GraphQLClientObserver`, `GraphQLClientOutcome`; the module `graphql-tools-client`) |
| Run a document in-process in a test and assert on the response | `io.micronaut.graphql.tools.testing` (`GraphQLTester`, `GraphQLTestRequest`, `GraphQLTestResponse`; the module `graphql-tools-testing`) |
| Test a client against a stub GraphQL server that records what it receives | `io.micronaut.graphql.tools.client.testing` (`GraphQLStubServer`, `Reply`, `RequestMatcher`, `RecordedRequest`; `GraphQLFixtures` and `WireAssertions` for a recorded response and the JSON a client sent) and `io.micronaut.graphql.tools.client.testing.junit` (`GraphQLStubExtension`; the module `graphql-tools-client-testing`) |
| Tell an omitted argument from an explicit `null` | `io.micronaut.graphql.tools.input` (`ArgumentValue`) |
| Accept or reject a `graphql-transport-ws` or Apollo `graphql-ws` connection, with attributes | `io.micronaut.graphql.tools.websocket` (`GraphQLConnectionInterceptor`, `GraphQLConnectionRequest`, `GraphQLConnectionResult`) |
| Wire a directive | `io.micronaut.graphql.tools.directive` (`SchemaDirective`) |
| Read what the schema is bound to | `io.micronaut.graphql.tools.manifest` (`BindingManifest`) |
| Consume the generated server binding index | `io.micronaut.graphql.tools.generated` (`GraphQLGeneratedBindings`, experimental; normally used by generated code) |
| Add values to the GraphQL context of each operation | `io.micronaut.graphql.tools.execution` (`GraphQLContextContributor`, `GraphQLExecutionRequest`, `GraphQLTransport`, `DataLoaderBatchStatistics`, `GraphQLDataLoaderOptionsCustomizer`) |
| Observe each request (experimental) | `io.micronaut.graphql.tools.execution` (`GraphQLRequestObserver`); tags of the request timer: `io.micronaut.graphql.tools.micrometer` (`GraphQLMeterTags`); attributes and name of the request span: `io.micronaut.graphql.tools.opentelemetry` (`GraphQLServerRequest`) |
| Set the locale, execution id, root or local context of each operation | `io.micronaut.graphql.tools.execution` (`GraphQLExecutionInputContributor`, experimental) |
| Hear the depth and complexity of each operation and each rejection by a limit | `io.micronaut.graphql.tools.execution` (`GraphQLProtectionListener`, experimental) |
| Keep persisted queries in your own store (`micronaut.graphql.tools.persisted-queries`) | `io.micronaut.graphql.tools.persisted` (`PersistedQueryStore`) |
| Wrap the data fetchers of selected fields | `io.micronaut.graphql.tools.execution` (`GraphQLFieldFetcherDecorator`, `FieldDescriptor`, `FieldExecutionKind`) |

Do not import any type annotated `@Internal`, and nothing from a package named `internal`.

### The public API snapshot

Each published module with classes keeps a reviewed listing of its public member signatures, `<module directory>/api/<module name>.api` (for example `graphql-tools/api/micronaut-graphql-tools.api`). `./gradlew apiCheck` (also part of `check` and `build`) generates the listing from the main classes with `javap` and fails when it differs from the file, printing each removed and added signature. A build with no signature change passes without touching the files. `micronaut-graphql-tools-opentelemetry` has no public type, so its file is empty; `micronaut-graphql-tools-bom` has no classes and no file.

The listing holds every `public` and `protected` member (with generic types and constant values) of every `public` type, and of its `public` and `protected` nested types, and the permitted subclasses of a sealed type. It leaves out the packages named `internal`, every type and member annotated `@Internal`, the nested types of an internal type and the generated Micronaut `$...` classes. Members are sorted, so the order in the source does not matter, except the constants of an enum, which keep their declared order because that order is their ordinal. It does not record annotations, parameter names or the defaults of annotation members, and it is not a binary compatibility check: japicmp stays off until a final release.

When you change a public signature on purpose, run `./gradlew apiDump` (or `./gradlew :<module>:apiDump`), read the diff of the `api/` files, and commit it in the same pull request as the change. Another pull request that changes a public signature conflicts with the file: merge `2.0.x`, run `apiDump` again and review the result. The listing is the same on JDK 25 and 27 and on every graphql-java leg. The tasks of the listing are cacheable, and the tests of the tasks (`buildSrc/src/test`) run in `./gradlew buildSrcTest`, which `check` of the root project runs when `buildSrc` changed.

### Current layout

This is the layout of the code now. `graphql-tools` is the library, `graphql-tools-binding` the shared binding rules, `graphql-tools-processor` the compile-time checks, `graphql-tools-scalars` the standard scalars, `graphql-tools-micrometer` the request metrics, `graphql-tools-opentelemetry` the request and field spans, `graphql-tools-upload` the file upload, `graphql-tools-security` the Micronaut Security integration, `graphql-tools-testing` the in-process tester, `graphql-tools-client` the GraphQL client (so far its annotations and its request, response, error and exception types), `graphql-tools-client-testing` the stub server for tests of a client, `graphql-tools-codegen` the code generator library (its options model, entry point, schema loader and IR so far), `graphql-tools-maven-plugin` the Maven plugin that runs it, `graphql-tools-gradle-plugin` the Gradle plugin of the generator and `test-suite-tck` the execution-behaviour TCK of this repository. In the audience column, `Mixed` means the package holds public API and `@Internal` types, and `Internal` means every type is implementation. `Build-tool surface` means the package belongs to a build tool (the code generator, the Gradle plugin or the Maven plugin): its Java types are not frozen, and the supported surface of the tool is in the stability section of the public API page (`src/main/docs/guide/publicApi.adoc`).

| Package | Module | Audience | Holds |
| --- | --- | --- | --- |
| `io.micronaut.graphql.tools` | graphql-tools | Public API | No types: the namespace of the packages below |
| `io.micronaut.graphql.tools.config` | graphql-tools | Public API | The configuration class, `GraphQLToolsConfiguration` |
| `io.micronaut.graphql.tools.customizer` | graphql-tools | Public API | The six `*Customizer` interfaces, `GraphQLErrorsCustomizer` among them |
| `io.micronaut.graphql.tools.error` | graphql-tools | Public API | `GraphQLExceptionMapper` and `GraphQLExceptionContext`: the mapping of the exceptions that resolvers throw to errors |
| `io.micronaut.graphql.tools.mapping` | graphql-tools | Public API | `SchemaMappingDictionary`, `GraphQLScalarMapping` and the mapping contexts |
| `io.micronaut.graphql.tools.directive` | graphql-tools | Public API | `SchemaDirective` |
| `io.micronaut.graphql.tools.input` | graphql-tools | Public API | `ArgumentValue` |
| `io.micronaut.graphql.tools.manifest` | graphql-tools | Public API | `BindingManifest` |
| `io.micronaut.graphql.tools.generated` | graphql-tools | Public API | Experimental SPI implemented by generated server code; consumed by startup binding |
| `io.micronaut.graphql.tools.execution` | graphql-tools | Public API | `GraphQLContextContributor`, the experimental `GraphQLExecutionInputContributor`, the experimental `GraphQLProtectionListener`, the read-only `GraphQLExecutionRequest` that they receive, the `GraphQLTransport` kinds, the `GraphQLExecutionErrors` codes of the execution's own errors, the `DataLoaderBatchStatistics` of an execution, the `GraphQLDataLoaderOptionsCustomizer` of one batch loader, the `GraphQLRequestObserver` of a request, and `GraphQLFieldFetcherDecorator` with its `FieldDescriptor` and `FieldExecutionKind` |
| `io.micronaut.graphql.tools.persisted` | graphql-tools | Public API | The `PersistedQueryStore` of the persisted-query modes |
| `io.micronaut.graphql.tools.annotation` | graphql-tools | Public API | The annotations of resolver classes, methods, parameters and input classes |
| `io.micronaut.graphql.tools.resolver` | graphql-tools | Public API | The marker interfaces of resolver contracts: `QueryResolver`, `MutationResolver`, `SubscriptionResolver` and `TypeResolver<T>` |
| `io.micronaut.graphql.tools.websocket` | graphql-tools | Public API | The connection hook of the `graphql-transport-ws` and the Apollo `graphql-ws` endpoints: `GraphQLConnectionInterceptor`, the request it receives and the result it returns |
| `io.micronaut.graphql.tools.exceptions` | graphql-tools | Public API | The startup failure: `SchemaBindingException`, the one exception to catch |
| `io.micronaut.graphql.tools.internal.exceptions` | graphql-tools | Internal | The base classes of the failures and the aggregate of one binding run; the classes of each kind are in the sub-packages |
| `io.micronaut.graphql.tools.internal.exceptions.mapping` | graphql-tools | Internal | The failures of the mapping dictionary and of class and scalar mappings |
| `io.micronaut.graphql.tools.internal.exceptions.resolver` | graphql-tools | Internal | The failures of binding a field to a resolver method, its arguments and its return type |
| `io.micronaut.graphql.tools.internal.exceptions.implementation` | graphql-tools | Internal | The failures of finding the implementation and the type resolver of an interface, union or abstract type |
| `io.micronaut.graphql.tools.internal.exceptions.input` | graphql-tools | Internal | The failures of input types, their properties and enum values |
| `io.micronaut.graphql.tools.internal.exceptions.wiring` | graphql-tools | Internal | The failures of directive wiring and runtime wiring |
| `io.micronaut.graphql.tools.internal.exceptions.checks` | graphql-tools | Internal | The failures that the startup checks report: strict mode, unreachable types, schema coordinates |
| `io.micronaut.graphql.tools.internal.exceptions.configuration` | graphql-tools | Internal | The failures of the setup: configuration, the schema definition and schema discovery |
| `io.micronaut.graphql.tools.internal` | graphql-tools | Internal | The entry points of the binding: the factories, the eager binding, the bean selection and the shared helpers |
| `io.micronaut.graphql.tools.internal.registry` | graphql-tools | Internal | The runtime method processors that register the resolvers (not the compile-time processor module) |
| `io.micronaut.graphql.tools.internal.discovery` | graphql-tools | Internal | Schema discovery: reads the schema files into the type registry |
| `io.micronaut.graphql.tools.internal.resolver` | graphql-tools | Internal | The data fetchers and the type resolvers, the planning of resolver arguments, and the bean condition behind the resolver annotations |
| `io.micronaut.graphql.tools.internal.wiring` | graphql-tools | Internal | The runtime wiring generator, the wiring factory that picks the data fetcher and the type resolver of each field and type, the binders of root fields, object fields and returned types, and the directive wirings |
| `io.micronaut.graphql.tools.internal.wiring.interfaces` | graphql-tools | Internal | The binding of interface and union types: type resolvers of abstract types, the interfaces that declare each field and the interface field binder |
| `io.micronaut.graphql.tools.binding` | graphql-tools-binding | Public API | `BindingCode`, the registry of the error codes |
| `io.micronaut.graphql.tools.gradle.internal` | graphql-tools-gradle-plugin | Internal | The Gradle plugin's path validation tasks and shared filesystem path checks |
| `io.micronaut.graphql.tools.internal.error` | graphql-tools | Internal | The default `DataFetcherExceptionHandler` that hides messages and runs the exception mappers, and the mapper of `ConstraintViolationException` |
| `io.micronaut.graphql.tools.internal.execution` | graphql-tools | Internal | The library's GraphQL invocation: the executor hop, the per-execution state, the lazy DataLoader registry, the wrapper of a subscription stream and the step-aside rules |
| `io.micronaut.graphql.tools.internal.execution.disconnect` | graphql-tools | Internal | The watcher that tells an execution its client disconnected, and its Netty implementation, active only when the Netty server classes are on the classpath |
| `io.micronaut.graphql.tools.internal.execution.persisted` | graphql-tools | Internal | The rules of the persisted-query modes (`apq`, `allow-list`) and the default store of the queries |
| `io.micronaut.graphql.tools.internal.http` | graphql-tools | Internal | The HTTP endpoint that replaces the controller of `micronaut-graphql`, and the negotiation of the response media type and status that the multipart route shares |
| `io.micronaut.graphql.tools.internal.execution.shared` | graphql-tools | Internal | The cache that executions share for a batch loader: the store with its in-flight entries and the validation of its configuration |
| `io.micronaut.graphql.tools.internal.execution.timeout` | graphql-tools | Internal | The scheduler of the operation and field timeout timers, which drops a cancelled timer at once, and the per-field timeout instrumentation; it starts no thread until a timeout is configured and a timer is scheduled, and its timer thread only submits the completion and the cancellation of a timed-out operation to the executor of the operations or to its own bounded pool |
| `io.micronaut.graphql.tools.internal.ws` | graphql-tools | Internal | The `graphql-transport-ws` and Apollo `graphql-ws` handlers, the interceptor call they share, and the state of their connections |
| `io.micronaut.graphql.tools.internal.observer` | graphql-tools | Internal | The observer SPI of the batches (`BatchObserver`) and the one `Instrumentation` bean that calls the request observers (`GraphQLRequestObserver`, public in the execution package), which the Micrometer and OpenTelemetry modules implement |
| `io.micronaut.graphql.tools.internal.protection` | graphql-tools | Internal | The cache of parsed documents of the protection settings |
| `io.micronaut.graphql.tools.internal.kotlin` | graphql-tools | Internal | Kotlin `suspend` resolvers and `Flow` subscriptions: the beans that start the coroutine and adapt the flow, active only when the Kotlin coroutine classes (and kotlinx-coroutines-reactive for a `Flow`) are on the classpath |
| `io.micronaut.graphql.tools.internal.input` | graphql-tools | Internal | The conversion of argument and input values, and the input type binder |
| `io.micronaut.graphql.tools.internal.checks` | graphql-tools | Internal | The startup checks and validators: strict mode, unreachable types, schema coordinates, the directive wiring check and the mapping dictionary |
| `io.micronaut.graphql.tools.internal.manifest` | graphql-tools | Internal | Recording and writing the binding manifest at startup |
| `io.micronaut.graphql.tools.internal.model` | graphql-tools | Internal | The runtime model the binding reads: the resolver registry, the introspection registry, the type and bean models |
| `io.micronaut.graphql.tools.binding.internal.client` | graphql-tools-binding | Internal | The rules of the client: the client directories, the assembly of an operation document and its validation against a client schema |
| `io.micronaut.graphql.tools.binding.internal.client.method` | graphql-tools-binding | Internal | The rules of the methods of a client: the parameters against the variables of the operation, and the result type against the selection |
| `io.micronaut.graphql.tools.binding.internal.finding` | graphql-tools-binding | Internal | Findings and their rendering |
| `io.micronaut.graphql.tools.binding.internal.manifest` | graphql-tools-binding | Internal | The binding manifest renderer and the schema hash |
| `io.micronaut.graphql.tools.binding.internal.membership` | graphql-tools-binding | Internal | The rule that a union or interface member is not mapped to a disjoint class |
| `io.micronaut.graphql.tools.binding.internal.meta` | graphql-tools-binding | Internal | The resolver contracts annotation |
| `io.micronaut.graphql.tools.binding.internal.model` | graphql-tools-binding | Internal | The model of classes and members that the rules read |
| `io.micronaut.graphql.tools.binding.internal.plan` | graphql-tools-binding | Internal | The binding plan and the bean model |
| `io.micronaut.graphql.tools.binding.internal.rules` | graphql-tools-binding | Internal | The per-class rules and their verdicts |
| `io.micronaut.graphql.tools.binding.internal.schema` | graphql-tools-binding | Internal | Reading the schema files and the schema model |
| `io.micronaut.graphql.tools.scalars` | graphql-tools-scalars | Public API | `StandardScalar`, the ids, default names and Java classes of the standard scalars |
| `io.micronaut.graphql.tools.scalars.internal` | graphql-tools-scalars | Internal | The factory that registers a mapping for each scalar, the reader of the configuration and the shared coercion |
| `io.micronaut.graphql.tools.scalars.internal.json` | graphql-tools-scalars | Internal | The JSON scalar |
| `io.micronaut.graphql.tools.scalars.internal.time` | graphql-tools-scalars | Internal | The `java.time` scalars and the builder that picks one from its format |
| `io.micronaut.graphql.tools.micrometer` | graphql-tools-micrometer | Public API | `GraphQLMetrics`, the names of the meters and tags, and `GraphQLMeterTags`, the tags that an application adds to the request timer |
| `io.micronaut.graphql.tools.micrometer.internal` | graphql-tools-micrometer | Internal | The Micrometer observer, the cap on operation names and the configuration of the metrics |
| `io.micronaut.graphql.tools.opentelemetry` | graphql-tools-opentelemetry | Public API | `GraphQLServerRequest`, the request that the extractors of the request span receive |
| `io.micronaut.graphql.tools.opentelemetry.internal` | graphql-tools-opentelemetry | Internal | The request span observer, the field span decorator and the wrapper that traces a field, the propagated context element and the configuration of the tracing |
| `io.micronaut.graphql.tools.upload` | graphql-tools-upload | Public API | `GraphQLUpload`, the name of the `Upload` scalar, the configuration key and the error code of an invalid multipart request |
| `io.micronaut.graphql.tools.upload.internal` | graphql-tools-upload | Internal | The multipart route, the reader of the `operations` and `map` parts and the `Upload` scalar |
| `io.micronaut.graphql.tools.security` | graphql-tools-security | Public API | `GraphQLSecurity`, the configuration prefix, the context key of the authentication and the error codes of a secured field, and `GraphQLRootFieldsHook` |
| `io.micronaut.graphql.tools.security.internal` | graphql-tools-security | Internal | The context contributor, the decorator and fetcher of the secured fields and the instrumentation of the hook |
| `io.micronaut.graphql.tools.testing` | graphql-tools-testing | Public API | `GraphQLTester`, `GraphQLTestRequest` and `GraphQLTestResponse`, the in-process tester and its fluent assertions |
| `io.micronaut.graphql.tools.testing.internal` | graphql-tools-testing | Internal | The context contributor that copies the values of a test request into the GraphQL context |
| `io.micronaut.graphql.tools.client` | graphql-tools-client | Mixed: public API and one helper | `GraphQLRequest`, `GraphQLResponse`, `GraphQLError`, `OperationDescriptor`, `OperationType`, `GraphQLMediaTypes` and `GraphQLClientAttributes`, the types of a call, and `DescriptorJson`, which is `@Internal` |
| `io.micronaut.graphql.tools.client.annotation` | graphql-tools-client | Public API | The annotations of a client: `GraphQLClient`, `GraphQLOperation` and `GraphQLVariable` |
| `io.micronaut.graphql.tools.client.exceptions` | graphql-tools-client | Public API | `GraphQLClientException` and its subclasses `GraphQLErrorsException` and `GraphQLTransportException` |
| `io.micronaut.graphql.tools.client.registry` | graphql-tools-client | Public API | `GraphQLHttpClients`, the registry of clients by service id or URL, which the named clients of the configuration resolve through |
| `io.micronaut.graphql.tools.client.observer` | graphql-tools-client | Public API | `GraphQLClientObserver` and `GraphQLClientOutcome`: the observer of the calls of a client, which an application registers on the builder or as a bean and the metrics module implements |
| `io.micronaut.graphql.tools.client.internal` | graphql-tools-client | Internal | The call path, the wiring of the client beans and the metadata annotation of an operation method |
| `io.micronaut.graphql.tools.client.internal.multipart` | graphql-tools-client | Internal | The multipart request of an `Upload`: finds the files while a request is encoded and builds the multipart body |
| `io.micronaut.graphql.tools.client.internal.serde` | graphql-tools-client | Internal | The Serde codec: the request serializer, the response envelope and the unwrapping deserializer |
| `io.micronaut.graphql.tools.client.internal.ws` | graphql-tools-client | Internal | The WebSocket transport of the client |
| `io.micronaut.graphql.tools.client.testing` | graphql-tools-client-testing | Public API | `GraphQLStubServer` and its `Builder` and `Stubbing`, the replies (`Reply`, `ReplyFunction`), `RequestMatcher` and `RecordedRequest`, `GraphQLFixtures` and `WireAssertions`, and the package-private helpers that read a request, write a reply and compare JSON |
| `io.micronaut.graphql.tools.client.testing.junit` | graphql-tools-client-testing | Public API | `GraphQLStubExtension`, the JUnit 5 extension that starts the stub server and injects it |
| `io.micronaut.graphql.tools.codegen` | graphql-tools-codegen | Build-tool surface | Build-tool surface: the generator options are supported (the Options page of the codegen guide); the Java types, `GraphQLCodeGenerator`, `Options` and its enums, `GenerationResult`, `GeneratedFile`, `Diagnostic` and `Origin`, are internals |
| `io.micronaut.graphql.tools.codegen.internal` | graphql-tools-codegen | Internal | The Kotlin names of the Java language types and the JVM parameter-slot widths that lowering and emission share |
| `io.micronaut.graphql.tools.codegen.schema` | graphql-tools-codegen | Build-tool surface | Build-tool internals (not frozen): `IrBuilder`, `IrResult`, `SchemaSource`, `OperationInput` and `SchemaFileSelector`: the loader that merges the schema files and the rules that lower them, and the operation documents of client mode, into the IR; the rest of the package is package-private |
| `io.micronaut.graphql.tools.codegen.download` | graphql-tools-codegen | Build-tool surface | Build-tool internals (not frozen): `SchemaDownload`, `SchemaDownloadRequest` and `SchemaDownloadException`: the introspection request of the Gradle task `downloadGraphQLSchema` and the Maven goal `download-schema`, and the conversion of the answer into sorted SDL; the rest of the package is package-private |
| `io.micronaut.graphql.tools.codegen.ir` | graphql-tools-codegen | Build-tool surface | Build-tool internals (not frozen): the IR nodes (`Ir`, `ModelType`, `InputType`, `EnumType`, `AbstractType`, `ScalarType`, `ResolverContract` and what they hold) and `IrSnapshot`, which prints an IR as text |
| `io.micronaut.graphql.tools.codegen.ir.shared` | graphql-tools-codegen | Build-tool surface | Build-tool internals (not frozen): the pieces of the IR nodes: `Names`, `Docs`, `AppliedDirective`, `TypeRef`, `BuiltinScalar`, `Coordinate`, `Operation`, `Presence` and `Wrapper` |
| `io.micronaut.graphql.tools.codegen.ir.client` | graphql-tools-codegen | Build-tool surface | Build-tool internals (not frozen): the IR nodes of client mode: `OperationDocument`, `Variable`, `Payload`, the selection nodes (`SelectionSet`, `SelectedField`, `SelectedArgument`, `InlineFragment`, `FragmentSpread`) and `FragmentDefinition` |
| `io.micronaut.graphql.tools.maven` | graphql-tools-maven-plugin | Build-tool surface | Build-tool surface: the goals `generate`, `verify`, `export-schema` and `download-schema` and their parameters (the Maven plugin page of the codegen guide) are supported; the Mojo classes `GenerateMojo`, `VerifyMojo`, `ExportSchemaMojo` and `DownloadSchemaMojo` are internals, and the other types of the package are package-private. |
| `io.micronaut.graphql.tools.gradle` | graphql-tools-gradle-plugin | Build-tool surface | Build-tool surface: the plugin `io.micronaut.graphql.tools`, its `graphqlTools` extension, its `codegen` spec and the tasks, as documented on the Gradle plugin page, are supported; the Java types, `GraphQLToolsPlugin`, `GraphQLToolsExtension`, `CodegenSpec` and `GenerateGraphQLTask` among them, are internals |
| `io.micronaut.graphql.tools.gradle.options` | graphql-tools-gradle-plugin | Build-tool surface | Build-tool internals (not frozen): the enums that mirror the enum options of the generator (`Language`, `Mode`, `ModelStyle`, `RootContracts` and the rest). Their constant names are supported, as the generator options of the codegen guide |
| `io.micronaut.graphql.tools.gradle.options.client` | graphql-tools-gradle-plugin | Build-tool surface | Build-tool internals (not frozen): the enums of the client-only options (`ClientStyle`, `ClientPackageLayout`, `OperationPackages`, `UnmappedScalars`, `DuplicateOperations` and `DeprecatedRequiredInputs`). Their constant names are supported, as the generator options of the codegen guide |
| `io.micronaut.graphql.tools.visitor` | graphql-tools-processor | Mixed: compiler plug-in | The compile-time `TypeElementVisitor` of the resolvers, loaded by the compiler and never imported, and `BindingRulesAccess`, `ProcessorOptions` and `ModuleOwnership`, which are `@Internal` (the benchmarks and the client visitor use them) |
| `io.micronaut.graphql.tools.visitor.client` | graphql-tools-processor | Compiler plug-in | The compile-time `TypeElementVisitor` of the client operations, loaded by the compiler and never imported |
| `io.micronaut.graphql.tools.tck` | test-suite-tck | Test helper | The TCK runner; not published |

Kotlin and Groovy sources need no `package-info`; the library modules are Java.

### Planned layout

The public API is split into its role packages (`annotation`, `config`, `customizer`, `directive`, `error`, `exceptions`, `execution`, `input`, `manifest`, `mapping`, `resolver` and `websocket`), and the root package `io.micronaut.graphql.tools` holds no types. The implementation side is split by responsibility too: `internal` holds the factories, the eager binding and the shared helpers, and `internal.exceptions` holds the base failure classes with one sub-package for each kind of failure. The packages of `graphql-tools-binding` already follow the convention and stay; whether `BindingCode` stays public is decided with the exception shrink. In `graphql-tools-processor`, only `visitor` remains. Each change that moves a public type gets an entry in [Breaking Changes](src/main/docs/guide/breaks.adoc) and in the [migration page](src/main/docs/guide/migration.adoc).

### How the build keeps this true

`PackageDocumentationSpec` fails when a Java package of a module in its list (the library modules and `test-suite-tck`) has no `package-info.java`, when a `package-info.java` has no description, when a package has more than 15 types without a listed exception, when the package list of this section differs from the packages of the code, or when `@Internal` on a package and the audience column of this section disagree.

## Benchmarks

The `test-suite-benchmarks` module measures the request hot path: a property fetch, a root method, a type resolver method
with its source, the conversion of scalar, enum, input object and list-of-inputs arguments, union and interface
resolution from four threads, a directive-wrapped fetcher, and a whole query over 1,000 and 10,000 objects with four
fields each. `BindingBenchmark` measures start-up: it starts a fresh application context and binds a generated schema of
100, 1,600, 3,000, 10,000 or 20,000 fields (the `fields` parameter: 10, 160, 300, 1,000 or 2,000 object types of 10 fields, generated by the
`generateLargeSchema` task), with the binding manifest recorded or not (`micronaut.graphql.tools.manifest.enabled`), one
invocation per context. The `shape` parameter is `rings` (the schema above) or `interfaces`, a generated interface-heavy
schema at 3,000 and 20,000 fields: object types of 10 fields in groups of ten, every type implementing a shared interface and the
interface of its group (which extends the shared one, so interfaces declare shared fields), a root field per group, and a
type-mapping dictionary with an entry for every object type and for the shared interface, a quarter of the object types mapped to a Java interface. It reaches the interface fixpoint,
the dictionary validation and the registry lookups that the rings barely reach. `RetainedHeapBenchmark` takes the same parameters and reports the heap a started context keeps
as the secondary result `retainedBytes`: the heap in use after a full collection with the context open, minus the heap
in use before the start. JMH's text summary adds the forks up for a secondary result, so the figure per fork is read from
the JSON. Both are measured cold, one fresh JVM per sample, only by `scripts/startup-report.py` (see below): the
`./gradlew :test-suite-benchmarks:jmh` task excludes them, and `ContextStartBenchmark`, `FirstRequestBenchmark` and `StartAndFirstRequestBenchmark` too, because its warm-up would start contexts in the same JVM first (run those three from the jar, below).

The benchmarks of the GraphQL client (its codec, a blocking call of an embedded server, its cold start) are the module `test-suite-benchmarks-client`, not
this one: they need the client, Micronaut Serialization, the Netty server and the HTTP client, and a start-up benchmark starts a context that holds every bean of its
classpath, so a jar with those dependencies binds slower and retains more heap than the reference commit (#1533). Do not add them to `test-suite-benchmarks`. The
allocation gates of the client stay in `test-suite-benchmarks` (one baselines file); its `allocationTest` source set is the only one that has the client module on its classpath.
Run them with `./gradlew :test-suite-benchmarks-client:jmh`; the nightly workflow does.

The benchmark jar generates the 1,600-field ring schema only, as before, so the other start-up benchmarks bind the same
schema as before. Each other size is generated into a jar of its own (`-PlargeFields=<fields>`, one size per build; add
`-PlargeShape=interfaces` for the interface-heavy schema, 3,000 fields by default; `-PlargeUnreturnedShared=true` leaves its `shared` root field out, so the interface `Shared` is one that no field returns; the dictionary maps `Shared`, which has no introspection, and the benchmarks fail at start if it does not), so
that the JVM of a size has no other size on its classpath. A jar packages one size and one shape, but JMH crosses every `@Param` value, so a direct run of the startup benchmarks passes `-p fields=<size> -p shape=<shape>` for the ones the jar was built with; `startup-report.py` does. `jmhSmokeTest` generates the 100 and 10,000-field schemas of both shapes in
its own source set and runs those two sizes only. Measured: the 100-field context retained 14.4 MB with all three sizes on the
classpath and 4.7 MB with the 100-field classes alone. The 10,000-field schema is 1,000 types in rings of 100 types, each reached from a root field of its own: graphql-java
builds the executable schema with one recursive call per type of a chain, so one ring of 1,000 types overflows the default
thread stack of a cold JVM, and the benchmark JVMs run on the default thread stack. Binding itself walks a chain with a work
stack (`DeepTypeChainSpec`). `ContextStartBenchmark`, `FirstRequestBenchmark` and
`StartAndFirstRequestBenchmark` separate the binding at startup from the first request: the same schema with
`micronaut.graphql.tools.eager-init` `true` or `false`, timing the context start, the first query after the start, and
both together (`./gradlew :test-suite-benchmarks:jmhJar`, then run the jar with `-f 10 -wi 0 -i 1 -bm ss` for a cold
JVM per sample; the jar leaves `BindingBenchmark` and `RetainedHeapBenchmark` out unless one is named, because it
generates the 1,600-field schema only). None has an allocation gate: a whole context start is not a path the library owns. A gain is claimed
only with a figure from these benchmarks.

`InvocationBenchmark` measures the executor hop of the execution model on plain graphql-java (`direct`, `hopVirtual`,
`hopPlatform`, `perFieldHop`: no library code) and behind the library's own invocation (`library` and `libraryNone`): one
operation over a root object (`query=root`) or over 1,000 objects (`query=items1000`), each object with ten property
fields and one method field. `mode=direct` runs `executeAsync` on the calling thread (the executor `none`),
`hopVirtual` and `hopPlatform` submit the whole execution to a virtual-thread executor or to a fixed platform pool and wait
(one hop per request), and `perFieldHop` wraps every method fetcher in `supplyAsync` on the virtual-thread executor (one hop per
method field; property fields never hop). `library` runs the same `GraphQL` behind the library's `GraphQLInvocation` with the
default executor (`blocking`), `libraryNone` with `none`; both wait for the result, so they include the `Mono` that the transport
subscribes to. Read `library` against `hopVirtual` and `libraryNone` against `direct`. Read the figure as the difference to `direct` for the same query: the time per
operation includes the calling thread waiting for the executor, and `gc.alloc.rate.norm` counts the allocation of every
thread, because the profiler sees the whole JVM (the allocation gate sees the calling thread only, which is why nothing here is gated).
`AsyncBoundaryBenchmark` prototypes the async boundary: a field returns a `CompletionStage` that completes on the calling thread
(`completion=sameThread`), on a pool thread or on a thread that implements Reactor's `NonBlocking` marker, with the
prototype boundary off or on. With it on, a field that completes on a `NonBlocking` thread completes its future on the request
executor, so its children leave the event loop. Before each trial both benchmarks run the operation once with a
`ThreadChanges` counter and fail when the counted hops differ from the expected ones (none for `direct`, one for the `hop`
modes, one per method field for `perFieldHop`; the `library` modes assert where the fetchers ran), so the number of hops is asserted, not assumed. The counter is not
attached to the measured operations. `jmhSmokeTest` runs every case.

Two checks run on every `./gradlew check`:

- `:test-suite-benchmarks:jmhSmokeTest` runs every JMH benchmark once in the test JVM (no fork, single shot), so the benchmarks
  compile and start. Its numbers mean nothing.
- `:test-suite-benchmarks:allocationTest` (in CI the `allocation` job of `gradle.yml`, one run per graphql-java leg, one after the other; `build` leaves it out) fails when an operation allocates more than its baseline in
  `test-suite-benchmarks/allocation-baselines.properties`. It measures the bytes the calling thread allocates per operation
  (`getCurrentThreadAllocatedBytes`), discards the first round and takes the minimum of the others. Each operation runs
  in its own JVM, compiled by C1 only: the figure is every allocation the code performs, before the escape analysis of
  C2 removes some of them, so it does not change from one run, machine or JDK patch level to the next. (JMH's
  `gc.alloc.rate.norm` is the C2 steady state, so it is lower for some operations.) A path the library owns may allocate its baseline plus 0.5 bytes, so a path with a baseline of 0
  stays at 0. A whole query may allocate 5 percent more than its baseline, and only on the default graphql-java leg.
  Wall-clock time is never gated.
  `invocationOverhead` and `invocationSlope` gate the library's invocation with the executor `none` (the gates measure the
  calling thread, and a hop moves the work to another one): the first is the bytes that `invoke` allocates beyond a direct
  `executeAsync` of the same 10-field query (a budget of 1,024 B, and its recorded baseline), the second is that overhead at 1,000
  fields minus the one at 10 fields, which must stay within 0.5 B of its baseline of 0. `loaderOverhead` is the bytes that a
  request allocates in an application with 50 batch loader beans that it does not use, minus those with one (`benchmarks.loaders`
  selects the beans of `Loaders`): a registered but unused loader costs nothing, so the gate allows 0.5 B for each of the 49 and
  its baseline is 0. `injectedParameters` and `injectedStateParameters` gate a field with four and with three injected parameters (context, locale, context value, environment; request, optional response, principal): each allocates the argument array and nothing else (32 B).

To measure, run `./gradlew :test-suite-benchmarks:jmh` (two forks, the `gc` profiler; the allocation figure is
`gc.alloc.rate.norm` in bytes per operation) or `./gradlew :test-suite-benchmarks:jmh -Pjmh.profile=quick` for a short run. Narrow
it with `-Pjmh.includes=<regex>`, and pick the graphql-java leg with `-PgraphqlJavaLeg=ceiling` (`floor`, `default` or `ceiling`). The results are in
`test-suite-benchmarks/build/results/jmh/`. Run on an idle machine with a JDK the CI uses (Temurin 25), and quote the figures with
the JDK, the graphql-java leg and the error that JMH prints.

The start-up figures have one command. `python3 test-suite-benchmarks/scripts/startup-report.py` builds one jar per schema size
and runs `BindingBenchmark` and `RetainedHeapBenchmark` on each, with ten cold JVMs per case (`--forks` changes that). It
prints, for each case, the median binding time with the minimum and maximum, and the median `retainedBytes`, all taken
over the per-fork values in the JMH JSON. `--json <file>` keeps the JSON, `--previous <file>` prints the change against
an earlier JSON, `--reference-root <checkout>` runs another checkout's build in turn with this one and prints the change against it, and `--from <file>` reports a JSON without running anything. The report prints the JDK, so quote it with
the figures. The last jar it builds is a one-size jar: run `./gradlew :test-suite-benchmarks:jmhJar` again before the other benchmarks.

The `Performance nightly` workflow (`.github/workflows/perf-nightly.yml`) runs every night and on demand (Actions, "Run workflow"),
for each `ref` of its matrix (the default branch, `2.0.x`; the `1.0.x` line is not measured). Three jobs run on JDK 25, the
graphql-java `default` leg and `ubuntu-latest`, and each states them in its name:

- `jmh` runs the whole `:test-suite-benchmarks:jmh` suite (two forks, the `gc` profiler) and archives `jmh.json` and `jmh-report.md` as the
  `jmh-nightly-<ref>` artifact (90 days). `scripts/jmh-compare.py` writes the report into the job summary: the JDK and VM, the fork and iteration
  counts, the commit, the runner, and a row per benchmark with the previous and current score, the change, the error that JMH reports for each
  score (the spread of the repeated runs) and the bytes per operation. A row is flagged as a regression when the score is worse by more than 10
  percent (`--threshold`) and the two scores differ by more than the sum of their errors; the summary then lists each flagged benchmark with both numbers.
- `startup` runs the command above with `--reference-root` on a second checkout of the commit in `test-suite-benchmarks/startup-reference-commit`, and archives `startup-benchmark.json` and `startup-reference.json` as `startup-nightly-<ref>`. Both builds start their cold JVMs in turn on the same runner, so its summary prints the medians and the change against the reference of the same run; read that change first. The change against the last successful run is printed too, and it compares two runners (`test-suite-benchmarks/README.md`, "The start-up reference").
- `compile-time` runs `:test-suite-build:compileTimeBudget` and then `:test-suite-build:generationPerf` (the generation of a schema of 1,000 types and 20,000 fields: cold, warm, unchanged and edit times), and archives both profiles as `compile-time-nightly-<ref>`.

The previous run is the last successful run of the workflow. To read a result, open the run, read the summary and read the
allocation columns first: bytes per operation do not depend on the runner, while a time change inside the reported error is noise. To refresh a
baseline, there is nothing to edit: the next successful run becomes the baseline of the one after it, so run the workflow once on the commit that
should be the reference (a regression that stays on purpose is accepted this way). To compare a change with 2.0.x by hand, run the same commands
on each checkout and pass the 2.0.x JSON to `jmh-compare.py --previous` or `startup-report.py --previous`. The workflow is never part of the pull request gate: the figures are reported, not gated.

To compare two builds on a machine that is not idle, build one jar per checkout and case, and run
`python3 test-suite-benchmarks/scripts/startup-ab.py --fields <fields> --shape <shape> --forks 25 base=<jar> branch=<jar>`. It starts the
builds in turn, one cold JVM each, in a rotating order, and prints the medians, the quartiles, the range, the retained heap
and a 95 percent bootstrap interval of the median difference. A difference whose interval holds zero is inside the noise and
is not reported as a gain. The measured results of the binding changes are in `test-suite-benchmarks/README.md`.

When an allocation changes on purpose, record the new baselines of the three legs (`floor`, `default`, `ceiling`) and commit the file; the diff is the
review of the change:

```
./gradlew :test-suite-benchmarks:allocationTest -Pallocation.update
./gradlew :test-suite-benchmarks:allocationTest -Pallocation.update -PgraphqlJavaLeg=floor
./gradlew :test-suite-benchmarks:allocationTest -Pallocation.update -PgraphqlJavaLeg=ceiling
```

Baselines are keyed by operation, graphql-java leg and JDK feature version, and are recorded for JDK 25 (the only CI JDK; keys of
older JDKs in the file are not read by the gate on JDK 25). Run the update on 25 for the three legs.

## Creating a pull request

`2.0.x` is protected: every change goes through a pull request, and the pull request is squash-merged once the `required checks` status check is green. `required checks` is the only check the ruleset requires: it is the gate job in `gradle.yml`, and a job that must block merging is added to the `needs:` of that job (no ruleset edit). Every job of the workflow is in the gate, the native image jobs (`native (GraalVM 25, ...)`) included, and the branch does not need to be up to date with `2.0.x` before it merges. Merge with `gh pr merge <number> --squash` (or `Merge when ready` on the web): the pull request joins the merge queue, which runs every job and every leg on top of the current tip (the pull request run itself is light, see "What a pull request runs" below) and squash-merges only a green entry. Write the pull request body as the final commit message (see "One gate" in `MAINTAINING.md`).

- Create a branch, commit with `git commit -s` (DCO sign-off) and push it to your fork or to a branch of the repository.
- Use a [conventional commit](https://www.conventionalcommits.org/) style title for the pull request (`feat:`, `fix:`, `docs:`, `build:`, `ci:`, `perf:`, `test:`, `chore:`). It becomes the squashed commit message.
- Run `./gradlew build` before you push, and link the issue the change closes (`Closes #123`).
- Comments and docs give their reason in place. Do not cite decision IDs, design rule IDs or planning files, and do not link to notes kept outside this repository; cite an issue or pull request number instead. `python3 .github/scripts/check-planning-references.py` fails on the first three (the `actionlint` job runs it); reviewers check the links.
- Fill in the checklist of the [pull request template](.github/PULL_REQUEST_TEMPLATE.md).
- Send us a [pull request](https://help.github.com/articles/creating-a-pull-request).

### Release notes

Each change adds one release note, as its own file, so that two pull requests never edit the same line. A fix (`fix:`) or a feature (`feat:`) pull request adds exactly one new file under `src/main/docs/guide/release-notes/unreleased/`, named by its issue (`1589.adoc`). The file holds one line: the bullet of the release notes, for example `* Release notes (#1589): one fragment per change.`, with the issue of the change in the bullet. The release task sorts the files by issue, so a fragment never needs a place in the list.

A pull request that is not a fix or a feature adds no file or one. For a fix or a feature that has no effect a user sees, add a line `No release notes: <reason>` to the pull request body; the check (`.github/scripts/check-release-note.py`, run by the `consumer-name guard` job of `gradle.yml`) then passes without a file. Editing the body re-runs the check at once. The label `no-release-notes` counts too, but a label change starts no run, so it takes effect only with the next push. Do not edit the `== Unreleased` section of `releaseHistory.adoc`: the check fails when a pull request changes a line of it. The guide shows the fragments of the Unreleased section (the page includes them when it is built), so `./gradlew publishGuide` shows your note before the release.

The maintainer turns the fragments into a section of the release history when a release is cut (see [MAINTAINING.md](MAINTAINING.md#releases)): `./gradlew assembleReleaseNotes -PreleaseVersion=<version>`.

## Checkstyle

We want to keep the code clean, following good practices about organization, Javadoc, and style as much as possible.

Micronaut GraphQL Tools uses [Checkstyle](https://checkstyle.sourceforge.io/) to make sure that the code follows those standards. The configuration is defined in `config/checkstyle/checkstyle.xml`. To execute Checkstyle, run:

```
./gradlew <module-name>:checkstyleMain <module-name>:checkstyleTest
```

Before starting to contribute new code we recommended that you install the IntelliJ [CheckStyle-IDEA](https://plugins.jetbrains.com/plugin/1065-checkstyle-idea) plugin and configure it to use `config/checkstyle/checkstyle.xml`.

IntelliJ will mark in red the issues Checkstyle finds. Typical fixes are:

- Add one empty line before `package` in line 16
- Add the Javadoc for the constructor in line 27
- Add an space after `if` in line 34

The plugin also adds a new tab in the bottom of the IDE to run Checkstyle and show errors and warnings. We recommend that you run the report and fix all issues before submitting a pull request.

Any Checkstyle error in `src/main` or `src/test` fails the build: `checkstyleMain` or `checkstyleTest` ends with `BUILD FAILED` when a module has at least one error, and the CI build fails with it. Checkstyle warnings are printed; a task fails only when a module has more than 10 warnings. The Micronaut build plugin disables `checkstyleTest`, and the `graphql-tools-common` convention plugin enables it again so that test sources are checked too.

Three rules are suppressed for test sources only, in `config/checkstyle/suppressions.xml`, and only for paths under `src/test/java`:

- `VisibilityModifier`: fixture fields are public on purpose.
- `DesignForExtension`: stub and fixture classes are not designed for extension.
- `InnerTypeLast`: fixtures declare their nested types among their other members.

These rules still apply to `src/main`. Every other rule applies to test sources, including `MissingJavadocType`: each test type needs a one-line Javadoc.

## Releases

Milestone versions (`1.0.0-M<n>`) and release candidates (`1.0.0-RC<n>`) are published to the GitHub Packages Maven registry of this repository, and the latest release candidate of the 1.0 line is `1.0.0-RC3`. The final `1.0.0` release is a later manual step, taken after trials on real projects. There is no Maven Central, GitHub Release or snapshot publishing. A maintainer cuts a release by pushing a version tag on the branch of its line (`2.0.x` for a 2.x version, `1.0.x` for a 1.x version); the `Release` workflow (`.github/workflows/release.yml`) then builds the tagged commit, checks that the build version equals the tag and publishes the library, the annotation processor and the BOM. Contributors never publish. See [MAINTAINING.md](MAINTAINING.md#releases) for the steps and [quickStart.adoc](src/main/docs/guide/quickStart.adoc) for how to consume a release.

CI is one workflow, `.github/workflows/gradle.yml` (`Java CI`: build and tests, the native image tests, the Groovy native smoke test, the guide, the workflow lint (the `actionlint` job, which runs `jactionlint`), plus the `required checks` gate), with the shared tool setup in `.github/actions/setup-build`.

What a pull request runs and what `2.0.x` runs: a pull request run is light. It does the work of four jobs: `actionlint`, the `consumer-name guard`, `fast check` (compiles every source set of every module and suite on JDK 25, runs the API snapshot, checkstyle and spotless of every module, and `check` of the core, binding, scalars and Micrometer modules; sized for about 20 minutes) and, when you changed the guide build, `docs`. Every other job (`build` in all its legs, `allocation`, `check library`, `graphql-java compat`, `build tools`, `kotlin corpus`, `post-compile corpus`, `compile-time budget`, the native image jobs and `dependency cache`) is skipped on a pull request: it takes no runner and shows as skipped, and `required checks` accepts exactly those skips on a pull request. A green pull request therefore is not the verdict of the full matrix. `fast check` does not run: the drift fixtures (`driftFixtureTest`), `buildSrc/src/test` (`buildSrcTest`), the sample builds (`buildToolsTest`, the compile-time budget), the corpora, the kapt variant of the Kotlin generator suite, the Groovy native smoke script (`NativeSmoke.groovy`, interpreted by `nativeSmokeTest`, so no compile task covers it), the tests of the other modules, the example suites, the native images, and every graphql-java leg but the default. The merge queue, a push to `2.0.x` and a manual run run every job and every leg. A failure that only a heavy job shows (a native image, the graphql-java floor or ceiling, the allocation gate, the corpora, the sample builds, the compile-time budget, the tests of the other modules, the drift fixtures, the `buildSrc` tests) therefore shows in the merge queue run, which removes your pull request from the queue; fix it and add the pull request again. To see such a failure first, run the command of the matching row of the table in `AGENTS.md`, or, from a branch of this repository, start a full run with `gh workflow run gradle.yml --ref <branch>`. See [MAINTAINING.md](MAINTAINING.md#one-gate-the-pull-request-check-is-the-20x-check) ("A pull request run is light") for the rule, its enforcement and the trade-off.
