# test-suite-build

Gradle project `:test-suite-build`, folder `test-suite-build/`. Not published.

## Purpose

The proof that the build wiring of the compile-time checks works. Each sample is a small project that applies
`micronaut-graphql-tools-processor` the way a consumer's build does, and a spec builds it with Gradle TestKit or Maven
against the library published to `build/repo`. The tagged regions of the sample build files (`// tag::schema-dirs[]`, ...) are the
snippets that the compile-time guide page (#12) includes, so a documented snippet is one that a spec has built.

## Responsibility

- `samples/<name>`: one standalone Gradle build per tool, each with a Book resolver and a one-file schema in
  `src/main/resources/graphql`:

  | Sample | Processor path | How the option reaches the compiler | Schema as a task input |
  | --- | --- | --- | --- |
  | `java-gradle` | `annotationProcessor` | `-A` through a `CommandLineArgumentProvider` | `@InputFiles`, relative path sensitivity, on the provider |
  | `kotlin-ksp` | `ksp` | `ksp { arg(...) }` | explicit `inputs.files` on the `ksp*Kotlin` tasks |
  | `kotlin-kapt` | `kapt` | `kapt { arguments { arg(...) } }` | explicit `inputs.files` on `kaptKotlin` and `kaptGenerateStubsKotlin` |
  | `groovy-gradle` | `compileOnly` | `-D` in the `jvmArgs` of the forked `compileGroovy` | explicit `inputs.files` on `compileGroovy` |
  | `multi-module-gradle` | `annotationProcessor` of each module with resolvers | as `java-gradle`, reading the schema of another module | as `java-gradle` |

  `multi-module-gradle` has five modules: `schema` (the schema file), `model` (the classes the resolvers return and take: an
  object type, an enum, an input class), `books` and `authors` (resolver classes, one of them a type resolver for a model class
  of another module) and `app` (starts the application with `./gradlew :app:run`). Only `books` and `authors` apply the processor and
  the snippet, each with the schema directory of `schema`; `model` and `app` do not, so a schema edit leaves them up to date.
  What a feature module cannot know, a field that no module resolves, is reported by the startup of `app`. The snippet also
  passes `module.dir` (the project directory of the module), which lets the visitor reject a `schema.dirs` that an earlier module of the
  same JVM left behind.

- `samples/multi-module-maven`: a Maven reactor with `schema` (the schema file) and two modules with resolvers that read it and
  pass `schema.dirs` and `module.dir`. `MultiModuleMavenSampleTest` builds it, and builds it again with the snippet removed from the
  module built last: Maven compiles the reactor in one JVM, so without the check that module would pass against the schema of the one before it.
- `samples/maven-plugin-<language>` (`maven-plugin-java` and `maven-plugin-groovy`): Maven projects that declare the
  `generate` goal of `micronaut-graphql-tools-maven-plugin` (the tagged `plugin` snippet of the guide) and compile with their language. The
  Java sample compiles the enum, the records, the sealed interfaces and the name constants that the goal
  generated for its two schema files (and a removed schema file or type leaves no stale source), and the Groovy sample compiles the Groovy output
  of the goal for the same two schema files (the enum, the classes with properties, the sealed interfaces and the name constants, with no stale source
  or class after a removal). There is no Kotlin sample on the 2.x line. `MavenPluginSampleContract`
  asserts the goal runs at `generate-sources`, an unchanged run is skipped and a changed schema runs again, `-Dmicronaut.graphql.tools.codegen.package.name`
  and `.skip` bind, a missing option and a syntax error fail with their diagnostics; the Groovy sample shows that GMavenPlus ignores the
  compile source roots (the `sources` snippet is required). The Java sample also asserts that a schema edit rewrites only the affected file (the log counts and the modification times of the others), and the Groovy sample that GMavenPlus compiled them into Groovy classes.
- `samples/maven-reactor-mappings`: a Maven reactor with a generated mapping producer, a producer with only a hand-authored mapping, an ordinary dependency and a consumer. `MavenReactorMappingsSampleTest` builds through `generate-sources` before any module compiles, verifies generated and compiled hand-authored mappings, then cleans before asserting that a removed mapping is no longer available.
- `samples/kotlin-ksp-generated` and `samples/kotlin-kapt-generated`: Kotlin projects that apply the Gradle plugin with `language = Language.KOTLIN`, so
  the generator writes Kotlin sources into the Kotlin source set, and that declare the processor of the compile-time checks (KSP2 or kapt). A
  hand-written resolver implements a generated contract. `KotlinGeneratedGradleSampleContract` (run by `KotlinKspGeneratedGradleSampleTest` and
  `KotlinKaptGeneratedGradleSampleTest`) asserts that the generation, the processor and the Kotlin compiler run in that order, that an unchanged build
  skips the generation, that a schema edit regenerates the data class, and that a resolver that does not follow the edit fails the compilation.
- `samples/maven-plugin-client`: a Maven project with two executions of the `generate` goal in client mode, a catalog client (its schema
  and operations in one directory, one more directory of operations beside the project, the draft operations excluded) and an inventory
  client (another schema, package and output directory, no mappings file of its own); the tagged `client-executions` snippet is in the guide.
  `MavenPluginClientSampleTest` builds it: one package for each client that the project compiles, one mappings file for the module, an
  unchanged execution skipped while the other runs again after an edit of a document beside the project, the include and exclude rules, one
  `[duplicate-operation]` error that names both files (identical documents, different selections, different arguments), and the same
  output for any order of files and directories.
- `samples/gradle-plugin-download` and `samples/maven-plugin-download`: the download task and the download goal of the guide, with a client spec or execution that generates from the downloaded file (the Gradle one also in the Groovy DSL under `modes/groovy-dsl`). `GradlePluginDownloadSampleTest` and `MavenPluginDownloadSampleTest` run them against `IntrospectionServer`, a local endpoint that answers with `src/test/resources/introspection/catalog.json`, and assert the written SDL, the generation from it, that a build that does not name the task or goal asks no server, that no output shows the header value, and a failed download (the Maven test also an offline build).
- `samples/gradle-plugin-client`: a consumer that applies `io.micronaut.graphql.tools` by its marker, with only `build/repo` and Maven Central as repositories. It imports
  the Micronaut platform and the library BOM and declares the runtime, the processor and a CLIENT-mode spec. `GradlePluginConsumerTest` builds it: the generator,
  the client library, the runtime, the processor and the BOM resolve at the version of the plugin (`toolsVersions` lists them), the generated client
  model compiles, and an explicit client library of another version (a stub in a second repository) fails the generation task with the message of the plugin that names both versions.
- `samples/codegen-application`: the sample application of the code generation guide. It applies `io.micronaut.graphql.tools` (the Gradle
  plugin) and the compile-time processor, declares one package, and implements the generated contracts of a two-field schema in two classes
  with no other glue. `CodegenApplicationSampleTest` builds and runs it three ways, each with the settings file that the distribution page
  of the guide shows: from a repository (`settings.gradle.kts`, the GitHub Packages declaration with the repository of this build in its place),
  from Maven Local (`modes/maven-local.settings.gradle.kts`, a copy of `build/repo` as the local repository) and from an included build
  (`modes/included-build.settings.gradle.kts`, this checkout), and once more with the Groovy DSL files in `modes/groovy-dsl`. The Groovy DSL files are stored as `build.gradle.groovy` and `settings.gradle.groovy`, because the repository tracks no `*.gradle` file, and the test copies them to the Gradle names. The files carry the
  placeholder versions of the guide, which the test replaces with the versions of the build.
- `samples/codegen-application-maven`: the same application with the Maven plugin (`generate` goal and the processor in the compiler plugin), the
  plugin and the library resolved from `build/repo`; `CodegenApplicationMavenSampleTest` runs it with `compile exec:java`.
- `samples/gradle-dsl`: one build with two projects, `kotlin` and `groovy`, each with every assignment form of the guide's DSL page (`=`, `add`, `addAll`, `put`, `putAll`, `from`), a spec created with `codegenSpecs.register`, a lookup with `named` and a task that reads the output directory of a generation task. `GradleDslSamplesTest` builds it, and appends each form that the guide calls unsupported to a copy to check that it fails.
- `samples/gradle-catalog`: a build whose plugin and BOM versions come from `gradle/libs.versions.toml` (`[plugins]` and `[libraries]`), with `pluginManagement` that holds no version, in the Kotlin DSL and (`modes/groovy-dsl`) the Groovy DSL. `GradleDslSamplesTest` builds both with the version of the build under test.
- `samples/client-layouts`: a Gradle build with the client layouts of the code generation guide, each written as the guide shows it: two modules
  (`client-a`, `client-b`) that generate from one canonical schema and set of operations, a module with three generation units (`units`), a module with
  one client in each style (`styles`), a module with a flat and a split package layout of one legacy client (`packages`) and a module that maps a custom scalar (`scalars`). `ClientLayoutsSampleTest` compiles all of them.
- `samples/client-convention`: a Gradle build with a module that applies the plugin `io.micronaut.graphql.tools.client` with the preset `GENERATED_TYPES_CLIENT`, and an application that depends on it and compiles against the generated client and the client library without declaring the library. `ClientConventionSampleTest` builds it, checks the warning of a module without the Serialization processor and the override of one option of the preset.
- `groovy-dsl` of `samples/client-layouts` and `modes/groovy-dsl` of `samples/gradle-plugin-client`: the Groovy DSL scripts of the same builds. `GradleDslSamplesTest` replaces the Kotlin DSL scripts of a copy with them and builds it, so the Groovy variants of the client, styles, packages, units, canonical and scalar snippets of the guide are built too.
- `samples/<name>-maven` (`java-maven` and `groovy-maven`): Maven projects with a Micronaut 5 parent.
  Java passes the option as a `-A` compiler argument and puts the processor on `annotationProcessorPaths`; Groovy puts the processor on the `provided`
  scope and sets the option as a system property of the Maven JVM with `properties-maven-plugin`. The library comes from
  `build/repo` as a snapshot repository, and the library BOM manages the processor version.
- `src/test/java/.../build`: `GradleSampleContract` is what every Gradle sample must show: the option arrives (the
  visitor's summary note names the schema directory), a schema edit reruns the compile task, a drifted class fails with
  `[code] coordinate` and the schema location, a missing option fails with `processor-schema-not-configured`,
  `checks=false` compiles with one note, and the build cache outcome of a clean rebuild and of a relocated project is
  recorded (it is asserted for javac: `FROM_CACHE`). One subclass per sample names the compile task.
  The client options (#663) have the same three scenarios on the `catalog` client of each sample (`src/main/graphql/client`):
  an edit of an operation or of the client schema reruns the compile task, a drifted operation fails with
  `[client-document-invalid]`, a missing `client.dirs` fails with `[client-schema-missing]`, and `client.checks=false` passes
  with its note. Maven needs `mvn clean verify` after a client document edit; the Maven spec records what each sample does without it.
  `MavenSampleContract` is the Maven counterpart: the option arrives, a drifted class fails `mvn clean verify` with
  `[code] coordinate`, a missing option fails, and `-Dgraphql.checks=false` passes with the note. Maven does not track the
  schema directory: the compiler plugin of a Java project calls the classes up to date after a schema edit, so the
  documented rule is `mvn clean verify` after a schema edit. The spec shows it, and records what each sample does without
  `clean`; the startup still runs every check of the resolvers.
  `IncrementalCompilationContract` (one subclass per Gradle sample: Java, kapt, KSP, Groovy) is the incrementality proof (#13): it builds a copy of
  the sample with 22 classes twice, with the processor and as a control without it, applies the same edits to both (the body of a
  bean, the body of the resolver, the binary interface of `Book`, a new class with a stereotype the visitor does not claim, a
  deleted class) and asserts that the set of class files an incremental build rewrote (modification time, size or presence) is
  the same in both. The contract prints the rewritten set after every edit, on a pass too (`build-tools: <sample>: rewritten after an edit of ...`).
  A body edit of a leaf class also rewrites a pinned, named set where the build tool is fine-grained: javac rewrites exactly the edited class,
  its `$...$Definition` class and the `BeanDefinitionReference` entry of that definition (3 files, and no other source class, #149);
  KSP and kapt rewrite exactly the edited class and the module file of the compiler (2 files). Groovy, and the kapt interface, new class and
  deleted class edits, are non-incremental in Gradle by default (Groovy rewrites 72 to 75 files for every edit): those rows assert equality with
  the control build and pin no count. A failure lists the actual and the expected sets. Each state is also built from scratch in a copy, and must pass: an incremental build never fails where a clean
  build passes. A schema edit that drifts the resolver fails the incremental build with the code and the coordinate, and the repair
  passes. The specs record the clean and incremental times, with the JDK and the machine load, in `outcomes.txt`; they assert no time.
  `KotlinKspLooseNullabilityTest` and `JavaMavenLooseNullabilityTest` cover the processor option `loose.nullability`: the `kotlin-ksp`
  sample (`-PgraphqlLooseNullability`) passes by default and with `warn` and fails with `fail` on `Query.book`, a non-null return type at a nullable
  field; the `java-maven` sample (`-Dgraphql.looseNullability`) accepts every value and fails on a bad one. Only KSP reads Kotlin nullability: kapt reads
  Kotlin classes as Java stubs. There is no Kotlin Maven sample of the compile-time checks on the 2.x line. The guide page of the options includes their tagged snippets.
  `MultiModuleGradleSampleTest` adds, on top of the contract: every module compiles and `app` starts and answers a query through
  the resolvers of both feature modules; a schema edit reruns `books` and `authors` and leaves `model` and `app` up to date; a
  wrong argument type, a wrong argument name, or a model enum that drifts from the schema fails the compile task of the module
  whose resolver is affected, with the code and the coordinate, while the module next to it still compiles (`--continue`); a field
  with no resolver in any module compiles everywhere and fails `:app:run` with the coordinate; and a module that forgot the
  snippet, built after one that set it in the same daemon, fails with `processor-schema-not-configured` and its own directory.
- `profiler/`: the compile-time profile and budget (#418). `compile-time.scenarios` holds the gradle-profiler scenarios (a clean build, a
  body edit and a schema edit, each with the checks on and off, for `java-gradle`, `kotlin-ksp`, `kotlin-kapt`, `groovy-gradle` and
  `multi-module-gradle`; a document edit in place of the schema edit for the client samples `java-client-gradle`, `kotlin-ksp-client`
  and `groovy-client-gradle`); `profiler.init.gradle.kts` makes the edits inside the measured build and records the time of each compile task;
  `compile-time-budget.properties` is the budget; `CompileTimeBudget` compares the medians with it and writes the per-module report.
  `./gradlew :test-suite-build:compileTimeBudget -PgradleProfiler=<path to gradle-profiler>` runs all of it (CI job `compile-time budget`).
  `CompileTimeBudgetTest` runs in `buildToolsTest`: the scenario definitions and the budget check, with a measurement that exceeds its budget.
  A clean build with the checks on must stay within 1.25 times the build with the checks off, or within 500 ms of it (`CLEAN_RATIO_SLACK_MS`
  in `CompileTimeBudget`): only a build over both limits fails. The trimmed profile (fewer than 5 measured builds) uses
  900 ms (`TRIMMED_CLEAN_RATIO_SLACK_MS`) instead. The `compile-time budget` job runs it on pull requests, in the merge queue
  (`merge_group`) and on pushes to 2.0.x. In 2888 clean on/off pairs from 443 runs of that job since 2026-12-03 the largest difference
  was 736 ms (`kotlin-ksp`, run 48442796213); one pair was over 700 ms and none over 900 ms. The limit is that maximum plus a margin of
  about a quarter. The nightly profile keeps 500 ms. The 500 ms slack is sized from measurements, the median of the measured builds of the
  clean scenarios of all eight samples in 19 runs of the `compile-time budget` job on the hosted runner (passed and failed runs alike, 152
  pairs). A shared runner adds noise to a build that does not grow with the size of the build, so a ratio alone fails sub-second builds:

  | sample | checks-off build (ms) | on minus off, min / median / max (ms) | ratio, min / median / max | over 1.25 times |
  | --- | --- | --- | --- | ---: |
  | groovy-client-gradle | 1820 to 3299 | 15 / 135 / 264 | 1.006 / 1.054 / 1.117 | 0 of 19 |
  | groovy-gradle | 1843 to 3320 | 104 / 166 / 256 | 1.036 / 1.067 / 1.116 | 0 of 19 |
  | java-client-gradle | 590 to 1087 | 15 / 97 / 223 | 1.018 / 1.089 / 1.251 | 2 of 19 |
  | java-gradle | 607 to 1108 | 20 / 128 / 251 | 1.023 / 1.149 / 1.295 | 2 of 19 |
  | kotlin-kapt | 1120 to 2173 | -57 / 86 / 265 | 0.964 / 1.060 / 1.187 | 0 of 19 |
  | kotlin-ksp | 1425 to 2498 | -1 / 123 / 259 | 0.999 / 1.063 / 1.135 | 0 of 19 |
  | kotlin-ksp-client | 1403 to 2414 | -15 / 109 / 356 | 0.993 / 1.064 / 1.172 | 0 of 19 |
  | multi-module-gradle | 1094 to 1922 | 48 / 186 / 393 | 1.029 / 1.129 / 1.234 | 0 of 19 |

  The difference ranged from -57 to +393 ms for every sample whatever the size of the build, and about 100 to 190 ms of it is the cost of
  the checks themselves. Four of the 152 pairs were over 1.25 times, all of them noise (differences of 179, 185, 211 and 223 ms; 922 ms
  against 737 ms is one), and a later failed run on a pull request measured 1279 ms against 952 ms (a ratio of 1.34, +327 ms), still within
  the range of the other samples. The slack is the maximum, 393 ms, plus a margin of about a quarter. A real regression exceeds both limits:
  a clean build of 3000 ms against 1000 ms fails, and the absolute budget of each sample (`compile-time-budget.properties`) still holds.
- `profiler/generation.scenarios` and `samples/generation-perf`: the generation profile (#130). The sample applies the Gradle plugin by its marker
  to a Java project whose schema is not checked in: `SyntheticSchema` writes it (1,000 types, 20,000 fields: the root type, 849 object types of 20 fields,
  100 input types of 30 fields and 50 enums) into the copy that the scenarios run on. Five scenarios, each with the build time from gradle-profiler and
  the outcome, the task time and the action time of `generateGraphQL` and `compileJava` from `generation.init.gradle.kts`: `generate-cold` (a new daemon
  for every build, a clean output), `generate-warm` (a warm daemon, so the worker class loader is reused, a clean output), `noop` (nothing changed),
  `sdl-edit` (one field added to one object type) and `java-edit` (one unrelated class edited).
  `./gradlew :test-suite-build:generationPerf -PgradleProfiler=<path to gradle-profiler>` runs them and writes `build/reports/generation-perf/report.md`: the
  table with the JVM, the Gradle version and the machine (`GenerationPerf`). It fails when `noop` or `java-edit` runs the generator, when `generate-*` or
  `sdl-edit` does not, or when a median exceeds `profiler/generation-budget.properties` (`<scenario>.generate` is the median action time of the generator,
  `<scenario>.build` the median build time). `-Pprofiler.warmups` and `-Pprofiler.iterations` set the number of builds. `GenerationPerfTest` runs in
  `buildToolsTest`: a one-field edit rewrites the generated files of that type only, and the compiler rewrites that type and the types that refer
  to it; an edit of an unrelated class rewrites one class file, as it does in a copy of the sample without the plugin; an unchanged build is `UP_TO_DATE`.
  The nightly workflow runs the profile in its `compile-time` job.
- `profiler/large-schema/`: the large-schema spike (#665), a standalone Gradle build that is not part of `buildToolsTest`. `probe` holds one
  workload (a generated schema of 2,000 types and 250 operation documents; graphql-java parses and builds the schema, then parses and validates
  the documents) and three hosts for it: a javac processor, a KSP processor provider and a Groovy global AST transformation. `javac`, `ksp` and
  `groovy` are tiny projects with the probe on the processor path of their compiler. `run.sh [runs]` builds each in a Gradle JVM of its own
  and writes `timings.txt` (medians, the worst schema build, every run, the JDK and the machine load). It needs the network once for the
  Kotlin and KSP plugins: `mise exec -- test-suite-build/profiler/large-schema/run.sh 5`. It asserts nothing; the budgets it is read against are
  in #665 (cold schema build at most 2 s, warm validation of 250 documents at most 100 ms). The committed `timings.txt` is one run on a busy
  machine (load average about 30 to 38), so read it as a sample of that run, not as a general result; rerun `run.sh` on an idle machine to compare.
- The samples resolve the library from `build/repo`, as published, so the processor jar they use is the real one: it registers the visitor and only the visitor.

Not in this module: the visitor and its options (`graphql-tools-processor`), the binding corpus, and the example applications.

## Who uses it

Maintainers and CI (the gated job `build tools`). Application developers copy the tagged regions of the sample build files.

## Public and internal

Nothing here is a library API.

## Relation to other modules

- Publishes nothing, depends on no other module at build time of its own sources. `buildToolsTest` depends on the
  `publishAllPublicationsToBuildRepository` tasks of `graphql-tools`, `graphql-tools-binding`, `graphql-tools-processor`
  and `graphql-tools-bom`.
- The plugin versions of the samples are read from the root `build.gradle.kts`, the Micronaut platform version from
  `gradle/libs.versions.toml`.

## Build and test

JDK 25 (the CI job's JDK) or 21 and `mvn` on the path (`mise install` installs both); the specs need the network (the plugin portal and Maven Central) and take a few minutes.

```
./gradlew :test-suite-build:buildToolsTest
```

`build` and `check` do not run the specs (a sample build per spec is slow, and the graphql-java legs do not change what
they prove); `check` runs the license header check. The task is up to date never: it publishes the library first.
`build/reports/build-tools/outcomes.txt` lists the recorded outcomes.
