# Maintaining Micronaut GraphQL Tools

This is not an official Micronaut module yet. This file describes how this repository is run today.

## Repository rules

- `master` is protected by a ruleset. Direct pushes, force pushes and deletion are not allowed, and history is linear.
- Every change is a pull request. Only **squash merge** is enabled (merge commits and rebase merges are off).
- The only required status check is `required checks`, the gate job in `.github/workflows/gradle.yml`. It is green only when every job it lists under `needs:` succeeded. A new gated job goes into that `needs:` list, never into the ruleset: renaming a job or adding a graphql-java leg needs no ruleset edit.
- There is no admin bypass. A red, cancelled, pending or missing check blocks the merge. Review conversations must be resolved.
- The native image jobs (`native (GraalVM 25, graphql-java default|ceiling)`) and `native Groovy smoke` are in the gate like every other job of `gradle.yml`.
- Gradle build logic is Kotlin DSL only: `*.gradle.kts` files, Kotlin precompiled script plugins in `buildSrc`, and `*.init.gradle.kts` files. A pull request does not add or edit a Groovy DSL Gradle file (`*.gradle`), except one that migrates it to the Kotlin DSL. The rule covers build scripts only; the Groovy tests (the Spock specs and the Groovy example suite) are not affected. `.github/scripts/check-gradle-dsl.py` (run by the `actionlint` job, so part of `required checks`) fails when git tracks a file named `*.gradle`.

## One gate: the pull request check is the master check

A merge must never turn `master` red. Three rules make that structural; the workflow is the source of truth, and `.github/scripts/check-gate.py` (run by the `actionlint` job) fails the pull request that breaks one of them.

1. **Every job of `gradle.yml` is in the `needs:` of `required checks` and runs on every event.** A job with an `if:` (other than `${{ !cancelled() }}` on a job that needs `dependency-cache`) or a push-only job is rejected. `gradle.yml` is the only workflow that runs on a push to a branch, and its `push`, `pull_request` and `merge_group` events cover the same branches. Anything that is not a verdict on a commit (the canary, the start-up benchmark, the release) runs from a `schedule`, `workflow_dispatch` or a tag and never from a push to `master`, so a red run there is never mistaken for a broken `master`.

   Concurrency keeps the runner queue short: one group per ref, and a newer push to a pull request or to `master` cancels the run of the commit it supersedes, queued or running (a group per commit cancelled nothing, and none of fifty consecutive `master` runs finished). So `master` gets a verdict for its newest commit when merges pause long enough, and every pull request run builds the merge of the pull request with `master` as of the start of that run. A commit that keeps being superseded gets its one green full run on demand: `gh workflow run gradle.yml --ref master` (a manual run has a group of its own and is never cancelled; run it when the queue is short, and tag only a commit whose run is green). `check-gate.py` fails a per-commit group, a push that does not cancel and a missing `workflow_dispatch`.

   The native image jobs are the one place a pull request may skip work: when every changed path is on the allowlist of `.github/scripts/classify-changes.py` (the guide, markdown documents, tests of a library module, the build tools samples, the gate scripts and the issue templates), the jobs keep their names and finish green without building an image, because none of those paths is an input of an image. A build file, the workflow, the setup action, a main source, a test-suite file, the codegen test resources (test-suite-java compiles them) and any unlisted path build the images, and so does every push, merge queue run and manual run. `test-classify-changes.py` covers the rule and fails when a build file of a native suite starts to name a library test directory. The jobs that run the tests of those paths always run.
2. **The branch must be up to date with `master` before it merges.** The ruleset `protect-main` has `strict_required_status_checks_policy: true` ("Require branches to be up to date before merging"), so `required checks` is always a run on top of the current `master`. Without it, two pull requests that are each green on a stale base can merge into a red `master` (a semantic merge conflict: #399 added a benchmark that imported a class that #401 had moved, and `master` went red at `dd0258ff`). The cost is one "Update branch" click and one re-run when another pull request merged first. `gradle.yml` also has a `merge_group` trigger, so a merge queue can be switched on without a workflow change (GitHub offers the queue for organization repositories only, so it is not enabled here).
A title or body edit of a pull request (`pull_request` type `edited`) exists only so that the `consumer-name guard` reads the new text. On that action every step of every other job is skipped (`github.event.action != 'edited' || github.event.changes.base != null`), so the run costs seconds instead of the full matrix; the run has its own concurrency group, so it never cancels a real run of the same branch. Changing the base branch also fires `edited`; that is a real run (full matrix, group `code`), because the merge result against the new base was never built. `required checks` of an edit run (`.github/scripts/mirror-real-run.sh`) is green only when the newest real run of this pull request on the same commit has every gated job green. The run is tied to this pull request by its number and base branch (`pull_requests` of the run); a fork pull request has an empty list there, so it is tied by head repository and head branch instead, and the mirror fails when another pull request from that branch has the same head commit and another base. The real run's overall conclusion is not read: every job of it except `consumer-name guard` and `required checks` must be `success` (a missing, skipped, cancelled, timed out or still running job fails), and the jobs expected are those of the edit run itself. The guard is the one job an edit run still runs, so its verdict is the `needs` check of the edit run: a real run that failed only in the guard recovers when the text is corrected, and a forbidden name in the new text still fails. The mirror polls every 30 seconds for up to 85 minutes (one cheap runner slot) while that run is going, fails after 5 minutes when no real run of this pull request exists, and fails on timeout (re-run it after the real run ends). Every step of a gated job carries the same skip condition (alone or before `&&`); `check-gate.py` fails a step without it, and `test-check-gate.py` covers that rule. `test-mirror-real-run.py` covers the mirror with a fake `gh` and fixtures shaped like the Actions API (same commit on another pull request or base ignored, fork fallback, guard-only failure recovers, another failed or absent job stays red); both run in the actionlint job.

3. **The canary reports, it does not gate.** It runs nightly and on demand against versions Micronaut 4 does not support yet. A failure there is triaged into an issue; it blocks nothing.

One gap remains by design: a fork pull request gets no secrets, so its `consumer-name guard` does not scan (it exits green) while the `push` run on `master` does. Before squash-merging a fork pull request, run the same scan against its tree with the forbidden names yourself; a green `required checks` is not enough for it.

The ruleset is managed in the GitHub settings. The one change made for rule 2, through `gh api -X PUT repos/tailrocks/micronaut-graphql-tools/rulesets/27449469`, set `rules[type=required_status_checks].parameters.strict_required_status_checks_policy` from `false` to `true`; nothing else in the ruleset changed. To revert it, send the same call with `false`. If any other tool manages this ruleset, set the same field there too, or its next apply undoes the change.

## Job time limits

Each job of `gradle.yml` has a `timeout-minutes` limit, and GitHub cancels a job that runs past it, which turns `required checks` red even when the build itself passed. On a loaded runner the `build (Java 25, graphql-java default)` leg finished its Gradle build in 43 minutes, and the KSP2 and kapt comparison step that runs after it in the same job was then cancelled at the old 45-minute limit with `The job has exceeded the maximum execution time of 45m0s`. The `build` job therefore has 75 minutes (its slowest green leg in the sampled runs took 42 minutes), and `native` has 60 (a green default leg took 36 minutes). Keep each limit at least 25 percent above the slowest observed duration of its job. When a job's observed duration comes within that margin, raise its limit in the same change, and check a cancelled job's annotations for `exceeded the maximum execution time` before attributing the cancellation to anything else.

## Module layout and the binding rules

The modules, and what each may depend on:

- `graphql-tools-binding` (`io.micronaut.graphql.tools.binding`) holds the rule bodies: the schema rules (type extensions, the scalar table, wrapper and coordinate rules), the per-class rules (`ResolverClassRules`: method-to-field matching, the parameters of a resolver method against the arguments of the field, the return type wrappers against the field type, nullable primitives, and `check`, which runs them for one class and returns a `ClassVerdict`; `InputTypeRules`, `EnumTypeRules`), the finding model and its one renderer (`FindingRenderer`), the `BindingPlan` records with their `ManifestRenderer`, and the type-model SPI that the rules read (`TypeModel`, `JClass`, `JMethod`, `JProperty`, `TypeRef`; `BeanModel` for the whole-program planner). It depends on graphql-java and micronaut-core only. It never imports `io.micronaut.inject` and uses no reflection: `BindingArchitectureSpec` fails on either. Every type is `@Internal`; the code registry (#237) will be its one public type. It compiles with `--release 17`, and `:micronaut-graphql-tools-binding:check` runs in the JDK 17 job.
- `graphql-tools` (the runtime) depends on it with `api`. It holds the runtime adapter of the type model (`RuntimeTypeModel` over `BeanDefinition`, `ExecutableMethod`, `Argument` and `BeanIntrospection`; `RuntimeBeanModel`), the bean discovery, the configuration and the wiring. A rule body lives in `binding` or in no module twice; the runtime reads the type through the adapter and calls the rule.
- `graphql-tools-processor` holds the compile-time visitor (`io.micronaut.graphql.tools.visitor`). It compiles to Java 25 bytecode like every library module. Its main classpaths have no dependency on `graphql-tools` (`checkNoRuntimeDependency`, part of `check`). The element-based adapter of the type model and the visitor are #150.

- `graphql-tools-scalars` (`io.micronaut.graphql.tools.scalars`) holds the standard scalars: the `java.time` scalars, the JSON scalar and a selection of the extended scalars, each registered as a `GraphQLScalarMapping` bean by a factory that reads `micronaut.graphql.tools.scalars.*`. It depends on `graphql-tools` (for `GraphQLScalarMapping`), graphql-java-extended-scalars and the JSON API of Micronaut (`micronaut-json-core`), never on Jackson or on a Serde implementation. Its one public type is the `StandardScalar` enum; everything else is `@Internal`. It compiles to Java 25 bytecode. It is published like the other library modules (the list in `.github/gradle/publish-github-packages.init.gradle.kts`).

- `graphql-tools-micrometer` (`io.micronaut.graphql.tools.micrometer`) holds the request metrics.
- `graphql-tools-opentelemetry` (`io.micronaut.graphql.tools.opentelemetry`) holds the request and field spans; with `graphql-tools-micrometer` (the request metrics) it is a satellite of the library. They are named after their technology, as the modules of Micronaut Micrometer and Micronaut Tracing are, and the modules do not depend on each other. Micrometer and OpenTelemetry are `compileOnly` there: the beans that use one are conditional on its classes and on a `MeterRegistry` or `OpenTelemetry` bean, and no class outside the `Micrometer`/`GraphQLMetrics` named classes may name Micrometer types, nor outside the `Tracing` and `Span` named classes OpenTelemetry types (`MicrometerArchitectureSpec`, `OpenTelemetryArchitectureSpec`). The library has exactly one `Instrumentation` bean for them, `ObserverInstrumentation` in `graphql-tools` (package `internal.observer`), which calls the `@Internal` `RequestObserver` beans that each module contributes: a second `Instrumentation` in the chain costs every field about 550 bytes on graphql-java 21, and the allocation gate (`observedInvocationSlope`) fails on it. It implements request hooks only: a field-level hook would cost every field of every request. The field-wrapping classes (the `GraphQLFieldFetcherDecorator` that the library asks once for each field at startup, and the fetcher that traces one) live only in the OpenTelemetry module; it returns the offered fetcher for every unselected field and is never offered a trivial one. The only public type of the two is `GraphQLMetrics` (names); everything else is `@Internal`. Both compile to Java 25 bytecode and are published like the other library modules; a new satellite follows the same pattern and adds an observer, never an `Instrumentation`.

- `graphql-tools-security` (`io.micronaut.graphql.tools.security`) holds the Micronaut Security integration. Micronaut Security is compile-only: its beans are `@Requires(classes = ...)`, and the core library never depends on it. The principal reaches resolvers through a `GraphQLContextContributor` that copies the request's `Authentication` into the context once per execution; `@Secured` is a `GraphQLFieldFetcherDecorator` that decides at startup and returns the offered fetcher unchanged for an unsecured field (`SecuritySpec` keeps this); the `GraphQLRootFieldsHook` runs in one `Instrumentation` that exists only when a hook bean does. It compiles with `--release 17`, runs in the JDK 17 job and is published like the other library modules.
- `graphql-tools-upload` (`io.micronaut.graphql.tools.upload`) holds the `Upload` scalar and the route of the GraphQL multipart request specification. The route is a second `@Post` on the path of the transport with `consumes = multipart/form-data`, which wins over the transport's `*/*` route for that content type (`MultipartUploadSpec` and the `precedence` test of the suites keep this). It carries no `@ExecuteOn`: it calls the `GraphQLInvocation` bean, which does the executor hop (`UploadArchitectureSpec`). It reads JSON with the `JsonMapper` API only, never Jackson. Its one public type is `GraphQLUpload`; everything else is `@Internal`. It compiles with `--release 17`, runs in the JDK 17 job and is published like the other library modules.
- `graphql-tools-client` (`io.micronaut.graphql.tools.client`) is the GraphQL client for applications that call a server. Its packages are `client` (the root, public), `client.annotation` (public, empty for now) and `client.exceptions` (public) and `client.internal`, `client.internal.multipart`, `client.internal.serde` and `client.internal.ws` (internal). It depends on `micronaut-http-client-core` and the Micronaut Serialization API (`api`), and on the WebSocket client and the retry module (`compileOnly`). Its API never names a graphql-java, graphql-tools, Jackson or Reactor type, and `checkNoGraphQLJava` (part of `check`) fails when graphql-java or the graphql-tools runtime is on a main classpath. It compiles with `--release 17`.
- `graphql-tools-codegen` (`io.micronaut.graphql.tools.codegen`) is the code generator library: a plain Java library with no Gradle, Maven or Micronaut runtime types, which the Gradle and Maven plugins map onto one to one. It holds one public package: the entry point `GraphQLCodeGenerator`, the immutable `Options` record with its string form (`toMap` and `fromMap`, so a Gradle worker takes only a `Map<String,String>`), and the `Diagnostic` model. Its dependencies are graphql-java (the parser only), the Micronaut sourcegen generator (non-transitive, for its JavaPoet fork) and KotlinPoet, all versions managed by the Micronaut platform; they stay on the generator classpath of the plugins and never reach an application. `checkNoBuildToolOrRuntimeDependency` (part of `check`) fails when a main classpath holds a Gradle, Maven or Micronaut runtime dependency. It compiles with `--release 17`.
- `graphql-tools-maven-plugin` (`io.micronaut.graphql.tools.maven`) is the Maven plugin with the `generate` goal (#195): a plain Java module that depends on `graphql-tools-codegen` and the Maven API (compile-only, the Maven 3.9 line). Its mojo parameters are the components of `Options` by name, with the same defaults, and the hand-written `META-INF/maven/plugin.xml` (version-filtered by `processResources`, goal prefix `graphql-tools`) lists them. It writes the generated files, reconciles the previous run through an ownership manifest and skips an unchanged run by a fingerprint. It compiles with `--release 17`.
- `graphql-tools-gradle-plugin` (`io.micronaut.graphql.tools.gradle`) is the Gradle plugin of the code generator (plugin id `io.micronaut.graphql.tools`): the `graphqlTools { codegen { } }` extension, a cacheable task that runs the generator in an isolated worker, and the compile-time wiring of the schema directories. It has one public package, compiles to Java 25 bytecode against the Gradle API and supports Gradle 8.14 and the current 9.x. The generator is `compileOnly`, so it is never on the build-script classpath. Its TestKit scenarios run in `functionalTest`, not in `check`.
- `graphql-tools-testing` (`io.micronaut.graphql.tools.testing`) holds the in-process tester for application tests: it runs a document through the `GraphQLInvocation` bean with a synthetic HTTP request, so the contributors, the customizers, the request scope and the executor behave as for a request. The per-call context values and headers travel as attributes of that request and a `GraphQLContextContributor` copies them into the context. It is test-scope API: no native test, and it has no JUnit dependency (a failed assertion is an `AssertionError`). It compiles with `--release 17`.

Adding a module touches several lists of modules: `settings.gradle.kts` (the source), the publish init script, the summary of `release.yml`, the library-module list of the Java 25 target rule in `AGENTS.md`, `CONTRIBUTING.md`, the BOM README, the module and artifact tables of `README.md`, the list above and `PackageDocumentationSpec`. `.github/scripts/check-modules.py` (run by the `actionlint` job, so part of `required checks`) fails when one of them disagrees with `settings.gradle.kts`. A module that is not published is a `test-suite-*` module (the test suites, the benchmarks and the TCK) or a `docs-examples-*` module (the guide examples): the prefix is all the script and the BOM need.

The startup binding (`GraphQLRuntimeWiringGenerator`) is split by phase. Each phase class owns the mutable state it needs and hands the next phase an immutable result:

| Class | Phase |
|---|---|
| `SchemaCoordinateValidator` | explicit `@GraphQLSchemaCoordinate` declarations, before and after the binding |
| `DictionaryValidator` | the `SchemaMappingDictionary` against itself |
| `ArgumentPlanner`, `InputTypeBinder`, `ScalarMappings` | how parameters bind arguments (the rule is `ResolverClassRules.arguments`), and how input types, enums and scalars bind Java types |
| `GraphQLResolversRegistry`, `ReturnTypes` | which method binds a field (`ResolverClassRules.bindsField`) and how the return type is peeled (`ResolverClassRules.returnAdaptation`); both only follow the verdict |
| `BindingManifestRecorder` | collects the `BindingPlan` of the binding; `ManifestRenderer` renders it when the manifest is first read |
| `InterfaceFieldBinder` | fields that an object type shares with its interfaces; returns `InterfaceBindings` |
| `AbstractTypeWiring` | union and interface type resolution and its ambiguity check |
| `UnreachableTypeChecks`, `StrictModeChecks` | reachability and the strict-mode findings |

## Triage incoming issues

Issues and pull requests are tracked on the maintainers' "Roadmap to 1.0" project board. Labels in use:

- Kind: `type: bug`, `type: improvement`, `type: enhancement`, `type: docs`, `type: dependency-upgrade`, `type: breaking`, `type: task`, `type: decision`, `type: epic`.
- Priority: `priority: high`, `priority: medium`, `priority: low`.
- Size: `size: S`, `size: M`, `size: L`.
- Area: `relates-to: <area>` (for example `relates-to: build`, `relates-to: docs`, `relates-to: performance`).
- Workflow: `owner: maintainer`, `status: needs-decision`, `source: review`.
- Community: `help wanted`, `good first issue`, `question`, `duplicate`, `invalid`, `wontfix`.

The `type: *` labels also feed the generated release notes (`.github/release.yml`). New labels are created in the GitHub UI.

## Review pull requests

A pull request is ready to merge when:

- `required checks` is green on the current head commit.
- Every commit is signed off under the [Developer Certificate of Origin](https://developercertificate.org/) (`git commit -s`, a `Signed-off-by` line).
- The title follows the conventional commit style (`feat:`, `fix:`, `docs:`, `build:`, `ci:`, `perf:`, `test:`, `chore:`); it becomes the squash commit message.
- The code is of a minimum quality, uses the Micronaut APIs correctly, contains tests and updates the documentation.
- Linked issues are closed with closing keywords (`Closes #123`).
- No consumer, company or application names appear in code, docs, commit messages or pull request text.

Merge with "Squash and merge" only.

## Build plugin and Micronaut line

The 1.0 line stays on the micronaut-build plugin 7.6.x (`io.micronaut.build.shared.settings` in `settings.gradle.kts`) and on Micronaut 4.10.x, for the whole line, release candidates included. Patch updates inside 7.6.x and 4.10.x are allowed. micronaut-build 8.x comes with Micronaut 5, so that move belongs to the 2.0 line.

### 2.0 baselines

The 2.0 line (Micronaut 5) keeps every baseline of the 1.0 line that this section does not change. Issue #633 recorded the five rulings below. Each entry gives the ruling, what the branch does now and the evidence. Where the build and a ruling differ, the build is stated and the difference is named.

1. Bytecode: Java 25, JDK 25 only.
   - Ruling: #633 first chose `--release 17`. A later fact on #633 amends it: the Micronaut 5 artifacts are Java 25 bytecode (`micronaut-core` 5.3.1 has class-file version 69 and declares `org.gradle.jvm.version=25` in its Gradle module metadata), so a `--release 17` compile cannot resolve or read them. The target is set by the dependency, not chosen. The 1.0 line keeps Java 17.
   - Build: micronaut-build 8 defaults `javaVersion` to 25, and `buildSrc/src/main/kotlin/io.micronaut.build.internal.graphql-tools-common.gradle.kts` sets `options.release` from it. The test-module convention plugin sets source and target compatibility 25. Every job of `.github/workflows/gradle.yml` runs on JDK 25; the JDK 17 and 21 legs are removed (#641). `mise.toml` pins Oracle GraalVM 25, and `mise.jdk25.toml` and `mise.jdk27.toml` are the only overlays.
   - Trial: the `--release 17` compile was not rerun for this record; the evidence is the class-file version and the module metadata above.
2. graphql-java legs: floor 23.1 (amended from 21.5) and ceiling 26.2 stay.
   - Build: `gradle/libs.versions.toml` holds `floor-graphql-java = "23.1"` and `ceiling-graphql-java = "26.2"`. The default leg pins nothing: it uses the graphql-java version that `micronaut-graphql` 5.1.0 manages (26.0 for the Micronaut 5.2.10 platform).
   - CI: the `build` job runs `-PgraphqlJavaLeg=floor`, `default` and `ceiling`, the `graphql-java compat` job runs the ceiling leg against main code compiled on the default leg, and `dependency-cache` resolves the three legs. The result of each leg is the result of that job on the pull request; this section records no pass or fail of its own.
   - Amendment rule of #633: if the floor leg fails on Micronaut 5, the floor becomes the lowest 2.x minor that passes it, and the change is recorded here. Amendment: the floor leg failed with `NoClassDefFoundError` for `graphql/schema/SingletonPropertyDataFetcher`, which the Micronaut 5 GraphQL module's bean event listener links against. graphql-java 22.0 to 22.4 lack the class and 23.0 has it, so the floor is the 23 line at its newest release, 23.1 (its companions are extended-scalars 22.0 and extended-validation 22.0). The floor leg passes with it on `:micronaut-docs-examples-java:test`, `:micronaut-docs-examples-groovy:test` and `:micronaut-graphql-tools:test`.
3. Nullability: JSpecify on the 2.0 line, Micronaut annotations on the 1.0 line.
   - Ruling: no dual annotation on one line.
   - Build, partly done: the code that has to follow a Micronaut 5 signature does (the tests and the `GraphQLInvocation` of the Kotlin corpus read the nullable parameters that Micronaut 5 declares with JSpecify). The `client` module exposes `org.jspecify:jspecify` as an API dependency, and the code generator writes JSpecify annotations in client mode (`nullableAnnotation` defaults to `org.jspecify.annotations.Nullable` there). The library sources of the other modules still import `io.micronaut.core.annotation.Nullable` and `NonNull`, and the `nullableAnnotation` default in server mode is `io.micronaut.core.annotation.Nullable`. The move of those sources to JSpecify has not landed; it belongs to #637.
4. Kotlin Maven sample: dropped on the 2.0 line (#644).
   - Reason of the ruling: Micronaut Platform 5 does not support Kotlin with Maven. Kotlin stays covered by the Gradle samples (`kotlin-ksp`, `kotlin-kapt` and their client and generated variants in `test-suite-build/samples`).
   - Build: `test-suite-build/samples/kotlin-kapt-maven` (`KotlinKaptMavenSampleTest`) and `samples/maven-plugin-kotlin` (`KotlinMavenPluginSampleTest`, the Kotlin output of the code generator Maven plugin) are removed, with the Kotlin Maven snippets of the guide (`compileTime/setup.adoc`, `options.adoc`, `buildManifest.adoc`, and the Kotlin section of `codegen/mavenPlugin.adoc`, now a note). `migration/from1to2.adoc` states that Kotlin with Maven is not a supported 2.x setup. The Maven plugin still accepts `language` set to `KOTLIN`; no 2.x test covers it.
   - The 1.0 line keeps its Kotlin Maven sample.
5. Groovy and Kotlin toolchains.
   - Groovy 5 is the only Groovy leg of the library and its suites. `groovy = "5.1.3"` in `gradle/libs.versions.toml` is the version of the core BOM. Spock is the Groovy 5 build (2.4-groovy-5.0) that the platform manages.
   - One exception: the Gradle plugin tests run on the Groovy 4 that Gradle embeds, and a Spock build runs only on the Groovy line it names. They use `spock-core-groovy4` (`2.4-groovy-4.0`, strictly) from the catalog. The processor tests keep the Groovy 4 jar of `gradleTestKit()` off their class path, so that the Groovy 5 compiler is the one that runs.
   - Kotlin is 2.3.21 with KSP 2.3.13 (the plugin versions in the root `build.gradle.kts`; `kotlin-compiler` in the catalog follows them).
   - kapt stays. `test-suite-codegen-kotlin` runs with `-Pcodegen.kotlin.processor=ksp|kapt`, the Gradle build samples `kotlin-kapt` and `kotlin-kapt-generated` apply `org.jetbrains.kotlin.kapt`, and the `build` job on the default leg compares the binding manifests of the KSP and kapt runs and fails on a difference. This follows the condition of #633 (kapt stays only if it builds on Kotlin 2.3), as far as that CI job shows; no separate trial is recorded here.

Items that refer to this decision:

| Item | Area | What it carries |
|---|---|---|
| #636 | Build | micronaut-build 8, catalogs, Java 25 target, Gradle plugin 5, Shadow 9 |
| #637 | Runtime | The runtime port, including the JSpecify move of item 3 |
| #638 | Processor | The compile-time visitor on KSP2, kapt and Groovy 5 |
| #641 | CI | JDK 25 only, the graphql-java legs of item 2 |
| #639 | Tests | JUnit 6, Spock 2.4 and the Groovy 4 exception of item 5 |
| #644 | Build samples | The Maven plugin 5 and the drop of the Kotlin Maven sample (item 4) |
| #646 | Docs | The line table and the [migration page](src/main/docs/guide/migration/from1to2.adoc) |

This decision does not schedule the `1.0.0-RC1` cut.

## Branch model

Until the `1.0.0-RC1` tag exists, every change goes to `master` and the whole repository targets Micronaut 4. Micronaut 5 work does not start before that tag.

After the tag, the repository has one branch per Micronaut major, like Micronaut's own modules:

| Line | Branch | Micronaut | Tags | Accepts |
| --- | --- | --- | --- | --- |
| 1.0 | `1.0.x`, cut at the `1.0.0-RC1` tag commit | 4 | `1.0.0-RC<n>`, then `1.0.N` | Fixes and security only |
| 2.0 | `2.0.x`, the renamed `master`, the default branch | 5 | `2.0.0-M<n>`, `2.0.0-RC<n>`, then `2.0.N` | Everything else: features, API changes, refactors, new modules, dependency majors |

Rules for both lines:

- The same rules apply to each line branch: squash merge only, linear history, `required checks`, no admin bypass.
- A fix that exists on both lines goes to `1.0.x` first and is then forward-ported to `2.0.x`. A defect found only on `2.0.x` goes to `2.0.x`.
- A merge-up is not possible with squash merges and linear history, so a forward-port is a pull request made with `git cherry-pick -x -s` of the squash commit. A fix that does not apply is marked as not applicable with a reason. The original issue closes with the last port.
- A tag lies on its own line branch and publishes to GitHub Packages through the tag-triggered workflow only. The `2.x` versions are Micronaut 5, the `1.x` versions are Micronaut 4.
- Micronaut 5 is in scope for the `2.0.x` line only. The `1.0.x` line and every branch before the cut stay on Micronaut 4.
- The release candidate is the last version a maintainer tool publishes on a line. The final `1.0.0` and `2.0.0` are tagged by a human maintainer, never by automation.
- `1.0.x` is supported as long as Micronaut 4.10.x receives releases.

## Porting fixes between 1.0.x and the 2.0 line

- **Where a change goes.** A fix that applies to both lines is made on `1.0.x` first, then forward-ported to the 2.0 line. A defect found only on the 2.0 line is fixed there. A feature or refactor goes to the 2.0 line only.
- **Forward-port.** Cherry-pick the squash commit of the `1.0.x` pull request with `-x` and `-s`: `git cherry-pick -x -s <sha>`. `-x` appends `(cherry picked from commit <sha>)` to the message, and the ledger finds the port by that line. Open the pull request with the label `port: forward`. Squash merge keeps the body, so the line stays in the commit on the target.
- **Not applicable.** A fix that does not apply to the other line gets the trailer `Port: not-applicable` in its commit message (on the `1.0.x` commit, or in the pull request body that becomes it), with the reason as the subject or body text. Open the pull request with the label `port: not-applicable`. A commit already on `1.0.x` without the trailer is listed instead in `.github/port-ledger.txt` on the 2.0 line, one `<full sha> <reason>` per line.
- **Ledger.** `.github/scripts/port-ledger.py --source origin/1.0.x --target origin/master` lists each `1.0.x` commit since the cut that the target has neither ported nor marked, and exits 1 when there is one. Once master is renamed `2.0.x`, pass `--target origin/2.0.x`. The weekly audit (`port-ledger` job in `canary.yml`) runs it, and so does a maintainer before each `2.0.0-RC1` tag, who resolves what it lists first.
- **Closing.** The original issue closes with its last port or its `not-applicable` mark.
- The labels `port: forward` and `port: not-applicable` mark the pull requests of a port.

## Dependency upgrades

Renovate is configured in `.github/renovate.json`. Review its pull requests like any other: the same green `required checks` rule applies.

Renovate reads its configuration from the default branch only, so `.github/renovate.json` there serves both lines. `baseBranchPatterns` lists `$default` and `1.0.x`: both lines get update pull requests, titled with the base branch in parentheses and on `renovate/<branch>-...` branches. Each pull request targets its own line, runs the `required checks` of that line and automerges (patch, minor, digest and pin updates, squash) only when it is green; majors open a pull request and wait for a maintainer. A Renovate pull request is never forward-ported with `git cherry-pick -x -s`: each line receives its own.

Each release line has its own Micronaut bounds, set as `packageRules` scoped with `matchBaseBranches`. `1.0.x` stays on Micronaut 4 for good: its rules cap each Micronaut family at the 4 generation and disable major updates there, so only patch and minor updates land and a Micronaut 5 release is never proposed. The default branch (`$default`, Micronaut 5) caps each family at its Micronaut 5 major, for example `< 6` for the core family, `< 7` for micrometer, `< 9` for tracing and `< 4` for serde. Groovy and `io.micronaut.build.shared.settings` follow the same split. The rename of `master` to `2.0.x` needs no edit, because the rules name `$default`.

Check an edit with `npx --yes --package renovate -- renovate-config-validator --strict` from the repository root.

## Dependency downloads

Maven Central and the Gradle plugin portal sometimes answer HTTP 429, and the limit lasts minutes (a retry wait of seconds does not outlast it), so `gradle.yml` first cuts the requests and then retries what is left. The `dependency-cache` job runs before every other job: it resolves every configuration of every project on the floor, default and ceiling graphql-java legs, the Groovy compiler classpath of every `GroovyCompile` task, the KSP tool classpath (`kspClasspath`) of every KSP 2 task, and every configuration of `buildSrc` run as a build of its own, which is how `buildSrcTest` runs it (`.github/gradle/resolve-all-dependencies.init.gradle.kts`; Gradle resolves the Groovy and KSP classpaths in detached configurations when the task runs, and a build started from `buildSrcTest` gets no init script), copies the Gradle dependency cache, and saves it under a key made of the files that declare dependencies (`gradle/libs.versions.toml`, the wrapper properties, every `*.gradle.kts` outside the sample builds). If that job fails or is skipped, the jobs that need it still run (`if: ${{ !cancelled() }}`, so a cancelled run stops them): they run without the seed and download what they need, and `required checks` ignores a failure of this job alone (a cancelled one still fails it). Every other job (and the other workflows) restores that entry through `.github/actions/setup-build` and Gradle reads it as the read-only dependency cache (`GRADLE_RO_DEP_CACHE`), so it downloads only what the entry lacks. A run whose dependency files did not change finds master's entry and ends the job after the lookup; a pull request that changes them builds its own entry, which only that pull request reads. Raise the `v1` in the key in `setup-build` to rebuild the entries from nothing. The sample and TestKit builds share the Gradle home, so they read the entry too, but the dependencies only they use (the samples' own) still come from the repositories. The local Gradle build cache is not saved to the GitHub cache (two entries of 3.4 GB pushed the dependency entries out of the 10 GB the repository may hold). Gradle itself retries a 429 with a doubling wait (`gradle.properties`: 6 attempts from 4 seconds), and the Gradle steps of `gradle.yml` and the read-only steps of `canary.yml` and the `verify` job of `release.yml` run through `.github/scripts/retry-on-download-failure.sh`. It runs the build again (up to four attempts, none after 15 minutes) only when the output shows a download failure (or the `checkPom` message "declares a non-resolvable dependency", which a runner repository access failure also produces; a failed `checkPom` task does not count as a failed check), keeps the exit code and output of the last attempt, and never retries a run that also failed a test or check, or failed on anything but a download (`test-retry-on-download-failure.sh` tests this in the `actionlint` job). The publish step of `release.yml` is not wrapped: a publish is never retried automatically. The Maven samples retry 429 themselves, with more attempts than Maven's default. The `checkPom` task of micronaut-build downloads every dependency POM itself (no Gradle cache, no seed, no retry), so a 429 there fails the build as "declares a non-resolvable dependency". It therefore runs in one pull request job only, `build` on JDK 25 with the default graphql-java leg (the leg whose POM is published; `release.yml` runs it again before it publishes), and every other job of `gradle.yml` and `canary.yml` passes `-x checkPom`. That job passes `-PcheckPom.pomsDirectory=$HOME/checkpom-poms`, which `build.gradle.kts` turns into the `pomsDirectory` of every `PomChecker` task (one subdirectory per project, because the downloader writes a POM straight to its final path), and restores and saves that directory with `actions/cache` (key: the hash of the files that decide dependency versions; master saves it after a green build, a pull request only reads it). The downloader reuses a POM that is already in the directory.

## Releases

GitHub Packages pre-releases are published: milestone versions `1.0.0-M<n>` and release candidates `1.0.0-RC<n>` go to the Maven registry of this repository, `https://maven.pkg.github.com/tailrocks/micronaut-graphql-tools`. The 1.0 line ends with the release candidate `1.0.0-RC1`; the final `1.0.0` release is a later manual step, taken after trials on real projects. Maven Central, GitHub Releases and snapshots stay out of scope until the Foundation contribution. The groupId stays `io.micronaut.graphql.tools`; every consumer-facing page says that the artifacts are unaffiliated milestone previews until contributed.

`release.yml` and `.github/gradle/publish-github-packages.init.gradle.kts` are temporary files. They are kept through the 1.0 line, and at the Foundation contribution (#217) the Micronaut template workflows replace them and the init script is deleted.

To cut a release:

1. Check that `master` is green (`required checks`) at the commit to release, and that the `releaseHistory.adoc` section of the guide describes the release.
2. Create and push an annotated tag on that commit: `git tag -a 1.0.0-M2 -m "1.0.0-M2" <sha>` and `git push origin 1.0.0-M2`. The tag must match `^[0-9]+\.[0-9]+\.[0-9]+(-(M[0-9]+|RC[1-9][0-9]*))?$`: `X.Y.Z-M<n>` is a milestone, `X.Y.Z-RC<n>` is a release candidate (`n` starts at 1, no leading zero; `RC`, `rc1` and `RC0` are refused), and `X.Y.Z` is a final release. A milestone and a release candidate are pre-releases: both go to GitHub Packages only, never to Maven Central, and neither creates a GitHub Release. `.github/scripts/test-release-tag.py` (the `actionlint` job) checks that `release.yml` and the init script use this one pattern, with accepted and refused example tags. Version order is `1.0.0-M7` < `1.0.0-RC1` < `1.0.0`.
3. The `Release` workflow (`.github/workflows/release.yml`) starts on the tag push. `verify` builds the tagged commit exactly like the default leg of `gradle.yml` and checks that the build version equals the tag; only then does `publish` upload the library, the annotation processor and the BOM. It publishes from the tag's own sources, so no version bump commit is needed: the tag name is the version (`-PprojectVersion`).
4. To publish a tag that already exists and predates the workflow, run `gh workflow run release.yml --ref master -f tag=<tag>`. The workflow definition and the publishing setup (`.github/gradle/publish-github-packages.init.gradle.kts`) come from `master`, and the sources come from the tag.
5. After the `Release` workflow for a tag (milestone, release candidate or final release) has succeeded, bump the dependency versions in `README.md` and the Quick Start page (`src/main/docs/guide/quickStart.adoc`). Do not bump them while the workflow is still running or after it failed, because the artifacts are not yet published.
6. At each minor release, re-read the sources of the comparison table (`src/main/docs/guide/why/comparison.adoc`) against the versions it names, check whether newer versions of the other tools exist, and update the cells and the versions in the same change.

### Optional local artifact receipt

For a reproducible, non-gating check of the tag's local publication model, use a checkout of the exact tagged commit. Record `git rev-parse --verify HEAD^{commit}` as the build SHA (40 lowercase hexadecimal characters), set `tag` to the release version, and create a fresh repository directory with `receipt_repo="$(mktemp -d)"`. Run `./gradlew -Dmaven.repo.local="$receipt_repo" publishToMavenLocal -PprojectVersion="$tag"` once. This publishes to that temporary Maven repository only. Verify the POM for each published artifact at `$receipt_repo/io/micronaut/graphql/tools/<artifact>/<tag>/<artifact>-<tag>.pom`: `micronaut-graphql-tools`, `micronaut-graphql-tools-processor`, `micronaut-graphql-tools-binding`, `micronaut-graphql-tools-scalars`, `micronaut-graphql-tools-micrometer`, `micronaut-graphql-tools-opentelemetry`, `micronaut-graphql-tools-upload`, `micronaut-graphql-tools-security`, `micronaut-graphql-tools-testing`, `micronaut-graphql-tools-client`, `micronaut-graphql-tools-codegen`, `micronaut-graphql-tools-maven-plugin`, `micronaut-graphql-tools-gradle-plugin` and `micronaut-graphql-tools-bom`. Also verify the Gradle plugin marker POM at `$receipt_repo/io/micronaut/graphql/tools/io.micronaut.graphql.tools.gradle.plugin/<tag>/io.micronaut.graphql.tools.gradle.plugin-<tag>.pom`; the marker is separate from the plugin implementation artifact. Keep the tag, SHA, version and checked coordinates together as the receipt. This optional local check adds no release gate and does not establish that GitHub Packages accepted an upload; the `Release` workflow remains the publication record.

A published version is not replaced. If a release is wrong, fix it on `master` and release the next milestone or release candidate; deleting a version needs repository admin rights (GitHub refuses it for a public version with more than 5,000 downloads). The workflow uses the repository's `GITHUB_TOKEN` with `packages: write` and runs only in `tailrocks/micronaut-graphql-tools`. See "Consuming milestone previews" in the compatibility guide (`src/main/docs/guide/compatibility.adoc`) for how users read the packages. To build a version locally, see "Artifacts and versions" in [README.md](README.md).

## Foundation contribution checklist

The project is intended for later contribution to the Micronaut Foundation. Only the Foundation can publish under `io.micronaut`, so the contribution itself is a maintainer task. Which line is contributed is decided separately, after the branch cut (#658).

Done in this repository:

- The `io.micronaut` group and packages are kept, and the repository slug and project URL are set in `gradle.properties`.
- `README.md`, `CONTRIBUTING.md`, `MAINTAINING.md` and `SECURITY.md` say that this is not an official Micronaut module yet, and none of them claims Foundation ownership.
- Contributions use the DCO sign-off, and `CONTRIBUTING.md` documents it.
- The license header is one text (`config/HEADER`) on every Java, Kotlin and Groovy source of the library, the benchmarks and the test suites, and the build checks it.
- No workflow can publish publicly: `release.yml` runs on a tag and publishes to the GitHub Packages registry of this repository only, and no workflow has a Maven Central, GitHub Release, snapshot or documentation site publish step.
- No binary compatibility check runs. `findBaseline` reads only Maven Central and ignores milestones, so the check stays off until a first final release exists on Central.

Owner: maintainer, at the contribution:

- Replace `release.yml` and the init script with the Micronaut template workflows (Central Portal publishing, documentation to `gh-pages`), and delete the init script.
- Enable the binary compatibility check with `enabledAfter(<first final release on Central>)`.
- Review the badges and documentation URLs for the target repository, and move the security reporting address to the target repository.
- Replace the contributor, maintainer and security documents with the Foundation templates, and sign whatever contributor agreement the Foundation requires.
- Pick the contributed line (#658) and transfer or fork the repository.

