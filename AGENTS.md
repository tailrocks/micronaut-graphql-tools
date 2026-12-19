# Agent instructions

Micronaut GraphQL Tools is a generic, schema-first GraphQL library for Micronaut 4, with Java, Kotlin and Groovy as
equal languages. `CONTRIBUTING.md` (setup, tests, docs, benchmarks) and `MAINTAINING.md` (repository rules) are the
human guides. `.github/workflows/gradle.yml` is the source of truth for the checks: if this file and the workflow ever
disagree, the workflow wins, and you should fix this file in the same change.

## Setup

- Tools: `mise install` installs Oracle GraalVM 25 (the default JDK and `native-image`) and `jactionlint`. If mise reports
  that the configuration is not trusted, run `mise trust` first.
  For another JDK line, run `MISE_ENV=jdk17 mise install`, `MISE_ENV=jdk21 mise install` or `MISE_ENV=jdk25 mise install` once (Temurin).
- Run Gradle through mise: `mise exec -- ./gradlew <task>` uses the default JDK. For another JDK line, set the same
  `MISE_ENV` on the command, for example `MISE_ENV=jdk21 mise exec -- ./gradlew <task>`. The JDK of each check is in the table.
- Always use the Gradle wrapper (`./gradlew`). Do not install Gradle.

## Checks

Run the checks that cover what you changed, and before you push run the full build on JDK 21 or 25.

| Check | Command | When |
| --- | --- | --- |
| Full build, default leg | `./gradlew build` | Before every push (JDK 21 or 25) |
| Pull request run (CI job `fast check`) | `./gradlew classes testClasses serdeTestClasses functionalTestClasses allocationTestClasses jmhSmokeTestClasses jmhClasses clientSmokeClasses unresolvedDirsFixtureClasses apiCheck checkstyleMain checkstyleTest spotlessCheck :micronaut-graphql-tools:check :micronaut-graphql-tools-binding:check :micronaut-graphql-tools-scalars:check :micronaut-graphql-tools-micrometer:check -x checkPom` | What a pull request run shows on its own: every source set compiles, the static checks and the four fastest library modules pass (JDK 25). It leaves out the drift fixtures, `buildSrc/src/test`, the sample builds, the corpora, the kapt variant of the Kotlin generator suite, the Groovy native smoke script (`NativeSmoke.groovy`, interpreted by `nativeSmokeTest`) and the tests of the other modules. Everything else in this table runs in the merge queue (see Pull requests) |
| graphql-java floor leg | `./gradlew build -PgraphqlJavaLeg=floor` | Any change that touches graphql-java use (JDK 25) |
| graphql-java ceiling leg | `./gradlew build -PgraphqlJavaLeg=ceiling` | Same (JDK 25) |
| graphql-java compat leg | `./gradlew build -PgraphqlJavaLeg=ceiling -PgraphqlJavaCompileLeg=default` | Changes to main code (JDK 25) |
| Library on JDK 17 | `./gradlew :micronaut-graphql-tools:check :micronaut-graphql-tools-binding:check :micronaut-graphql-tools-processor:check :micronaut-graphql-tools-scalars:check :micronaut-graphql-tools-micrometer:check :micronaut-graphql-tools-opentelemetry:check :micronaut-graphql-tools-upload:check :micronaut-graphql-tools-security:check :micronaut-graphql-tools-testing:check :micronaut-graphql-tools-client:check :micronaut-graphql-tools-codegen:check :micronaut-graphql-tools-maven-plugin:check :micronaut-graphql-tools-gradle-plugin:check` | Changes to the library, binding, processor, scalars, client, codegen, Maven plugin or Gradle plugin module (JDK 17) |
| Example suites, JVM | `./gradlew :test-suite-java:test :test-suite-java:serdeTest :test-suite-serde:test :test-suite-kotlin:test :test-suite-kotlin:serdeTest :test-suite-groovy:test :test-suite-groovy:serdeTest` | Runtime and processor changes |
| Generator suites across languages | `./gradlew :test-suite-codegen-manifests:check` | Changes to the generator, its emitters or `config/codegen-suites` (runs the Java, bean, Kotlin and Groovy suites first, then compares their binding manifests) |
| Drift fixtures of the suites | `./gradlew :test-suite-java:driftFixtureTest :test-suite-kotlin:driftFixtureTest :test-suite-groovy:driftFixtureTest` | Changes to the processor or its registration (part of `check`; each runs a build of its own, `--no-daemon`) |
| Native image tests | `./gradlew :test-suite-java:nativeTest :test-suite-java:nativeSerdeTest :test-suite-serde:nativeTest :test-suite-kotlin:nativeTest :test-suite-kotlin:nativeSerdeTest :test-suite-codegen-java:nativeTest :test-suite-codegen-java-bean:nativeTest :test-suite-codegen-kotlin:nativeTest --no-parallel` | Runtime features (Oracle GraalVM 25, about 5 GB each) |
| Build wiring of the compile-time checks | `./gradlew :test-suite-build:buildToolsTest` | Changes to the processor's options, registration or documented build snippets (JDK 25 and `mvn`, needs the network; CI job `build tools`) |
| Kotlin cases of the binding corpus and the client corpus | `./gradlew :micronaut-graphql-tools-processor:corpusKotlin` | Changes to a visitor or to a corpus case (binding or client) with a `kotlin/` directory (JDK 25, needs the network; CI job `kotlin corpus`; `-Pcorpus.kotlin.processor=kapt` is the nightly variant) |
| Compile-time budget | `./gradlew :test-suite-build:compileTimeBudget -PgradleProfiler=<path to gradle-profiler>` | Changes to the compile-time checks or to `test-suite-build/profiler` (JDK 25, needs a gradle-profiler install; CI job `compile-time budget`, gated) |
| Generation performance | `./gradlew :test-suite-build:generationPerf -PgradleProfiler=<path to gradle-profiler>` | Changes to the generator, the Gradle plugin's generation task or `test-suite-build/profiler/generation.*` (JDK 25, needs a gradle-profiler install; prints the table of cold, warm, unchanged and edit times; nightly in the `compile-time` job) |
| Guide | `./gradlew docs` (as the bullet below says) | Docs or `snippet::` changes; then check the log (below) |
| Benchmarks | `./gradlew :test-suite-benchmarks:check` | Hot path, allocation or startup changes |
| Public API snapshot | `./gradlew apiCheck` (part of `check`); after an intended signature change `./gradlew apiDump`, then review and commit the `api/` files | Changes to a public or protected member of a published module (JDK 17, 21 or 25; same listing on every JDK and leg) |
| Build logic tests | `./gradlew buildSrcTest` (part of the root `check`) | Changes under `buildSrc` |
| Dependency seed | `./gradlew -I .github/gradle/resolve-all-dependencies.init.gradle.kts resolveAllDependencies -PgraphqlJavaLeg=<leg>` | A new kind of file that declares dependencies or repositories: add its path to the key hash in `.github/actions/setup-build/action.yml`, or a change to it does not rebuild the seed (needs the network; CI job `dependency cache`, which the other jobs read; a failure of it does not skip them) |
| Workflow lint | `mise exec -- jactionlint` and `python3 .github/scripts/check-gate.py` | Any change under `.github/` |
| Vulnerability audit | `.github/scripts/vulnerability-audit.sh` (needs `osv-scanner` from mise, the network and JDK 25) | Dependency changes; the canary workflow runs it weekly and on demand (job `vulnerability audit`); accepted findings go in `osv-scanner.toml` with a reason |
| Module lists | `python3 .github/scripts/check-modules.py` | Adding or renaming a module, or editing a list of modules (the `actionlint` job runs it) |
| Test naming guard | `python3 .github/scripts/check-test-names.py` | Adding or renaming a test class or method (Groovy `src/test/groovy` classes are `*Spec`, with no exemption; Groovy `serdeTest` retains matching `*Test` names across languages; Java and Kotlin test methods across test source sets have no `test` prefix (the Kotlin fixtures of the shared TCK scenarios excepted); the `actionlint` job runs it) |
| Gradle DSL guard | `python3 .github/scripts/check-gradle-dsl.py` | Adding or renaming a Gradle script (fails on a tracked `*.gradle` file; the `actionlint` job runs it) |
| Planning references | `python3 .github/scripts/check-planning-references.py` | Comments, docs or build files that might cite a decision id, a design rule id or a planning path (the `actionlint` job runs it) |

- Leg values are roles (`floor`, `default`, `ceiling`, `latest`). The floor and ceiling versions are in
  `gradle/libs.versions.toml`; the default leg takes the graphql-java that micronaut-graphql manages; `latest` is resolved in `build.gradle.kts`.
  `-PgraphqlJavaVersion` is rejected. `latest` is for the canary only.
- Groovy has no native test (Spock cannot run natively): the Groovy suite runs on the JVM, and `./gradlew :test-suite-groovy:nativeSmokeTest` builds the Groovy example's native executable and the native executable of the client smoke test, and asserts the GraphQL responses of the first and the client scenarios of the second (query, mutation, union, error and scalar cases; CI job `native Groovy smoke`, gated).
- Add `-PgraphqlJavaLeg=ceiling` to the native command to run it on that leg.
- Run the guide as `set -o pipefail; ./gradlew docs 2>&1 | tee docs.log`. `./gradlew docs` exits 0 even when a snippet is
  missing. CI fails on the log, so run this after `docs`:
  `grep -E 'NO FILE FOUND|not found in include file|include file not found|unexpected end tag|detected unclosed tag|mismatched end tag|unterminated .* block|Unresolved directive' docs.log`
  It must print nothing (grep exits 1 when there is no match, so read the output, not the status).
- Benchmarks: `:test-suite-benchmarks:check` runs a JMH smoke test and `allocationTest`, which fails when an operation allocates more
  than its baseline in `test-suite-benchmarks/allocation-baselines.properties`. A change that allocates more on purpose updates the
  baselines for the three legs on JDK 21 and 25 (`./gradlew :test-suite-benchmarks:allocationTest -Pallocation.update
  -PgraphqlJavaLeg=<leg>`) and commits the file. Wall-clock numbers come from `./gradlew :test-suite-benchmarks:jmh`, or from the
  cold-start run that `CONTRIBUTING.md` describes (`:test-suite-benchmarks:jmhJar`), with the JDK, leg and JMH output quoted. Never claim a speedup without one.

## Rules

- **Performance first** (the library's critical property). Judge every change by the request hot path, then startup and
  binding, then build time. Measure a performance claim; do not assume it.
- **Generic only.** No consumer, company or application names anywhere: code, tests, docs, comments, commit messages,
  branch names, and PR and issue text. On repository branches, CI scans the tree and the PR title and body for forbidden
  names and fails on a match. Fork pull requests get no secrets, so that guard does not run for them. Do not write such names, even to explain a change. Every feature has a generic motivation, a generic
  API, generic tests and docs, and no assumption about one application.
- **Java, Kotlin and Groovy are first class.** A TCK scenario runs in all three suites by design; the TCK rules (`scenarios.txt`, `cases.txt`, `tck-exemptions.txt`, shrink-only) are
  unchanged (`CONTRIBUTING.md`). Outside the TCK, a new scenario in all three suites (`test-suite-java`, `-kotlin`, `-groovy`) is justified
  only when the behavior is language-specific; otherwise use a corpus case, a golden or a property test (see "Testing rules"). A processor-only change is tested in `graphql-tools-processor`; the three suites apply the processor and have a `src/driftFixture` source set for drift fixtures. A guide example exists in all three suites with the same class name and tags, and is included
  with `snippet::` (`checkClientExampleParity` compares the client examples of the three `serdeTest` source sets).
- **Native.** Each runtime feature has a native test in `test-suite-java` and `test-suite-kotlin`; the Groovy example has the native smoke test. The generated-code suites (`test-suite-codegen-java`, `-java-bean`, `-kotlin`) run as `nativeTest` too; generated Groovy is JVM only. The client's native tests are the `serdeTest` source sets of those suites (`nativeSerdeTest`); the Groovy client has the client smoke test of `nativeSmokeTest`. The JDK HTTP transport has its own native test, `nativeSerdeJdkTest` (the same classes on the JDK client, on the core floor, with the cookie tests of `JdkTransportCookies`).
- **Client.** `graphql-tools-client` is a runtime library for applications that call a server. Its API names no graphql-java, graphql-tools, Jackson or Reactor type, and its main classpaths hold no graphql-java or graphql-tools runtime (`checkNoGraphQLJava`, part of `check`).
- **No Jackson in the public API.** Use Micronaut Serialization (`micronaut-serde`). Build input conversion on
  compile-time metadata (`BeanIntrospection`, Serde), not on an `ObjectMapper`. Input conversion is built from the bean
  introspection at startup (#37) and uses no Jackson; add none. The library declares no Jackson dependency (#36).
- **Dependencies.** Dependencies come from the Micronaut version catalog (`mn.*`) first; `gradle/libs.versions.toml` only holds what Micronaut does not manage; overrides need a recorded reason.
- **Micronaut line.** Follow the Micronaut major of the branch you change: Micronaut 4 conventions on `1.0.x` (this line), Micronaut 5 conventions on `2.0.x` only (see the branch model in MAINTAINING.md). Do not put Micronaut 5 changes on any branch before the 1.0.0-RC1 tag or on `1.0.x`. The rules of the 2.x line are the `AGENTS.md`, `CONTRIBUTING.md` and `MAINTAINING.md` on the `2.0.x` branch.
- **Publishing.** Nothing goes to Maven Central or GitHub Releases, and there are no snapshots; milestone (`X.Y.Z-M<n>`) and release candidate (`X.Y.Z-RC<n>`) versions are
  published to this repository's GitHub Packages (Maven) by a tag-triggered workflow only (never publish by hand).
  The workflow runs only in this repository.
- **Docs ship with the feature.** A new configuration key (`micronaut.graphql.tools.*`), public exception or public
  annotation is named in the guide or `README.md` in the same change. `DocsCoverageSpec` enforces this.
- **No references outside the repository.** Do not link to or cite planning notes, or files and repositories outside this
  one. Exceptions: the licence header in `config/HEADER`, and the links the guides already use (DCO, mise, Conventional
  Commits, Checkstyle).
- **Java 17 target.** Library modules (`graphql-tools`, `graphql-tools-binding`, `graphql-tools-processor`, `graphql-tools-scalars`, `graphql-tools-micrometer`, `graphql-tools-opentelemetry`, `graphql-tools-upload`, `graphql-tools-security`, `graphql-tools-testing`, `graphql-tools-client`, `graphql-tools-codegen`, `graphql-tools-maven-plugin`, `graphql-tools-gradle-plugin`) compile with `--release 17` (set in `buildSrc`). Do not use newer Java language or API features in library code.
- **Gradle build logic is Kotlin DSL only.** Build scripts are `*.gradle.kts` files, Kotlin precompiled script plugins in `buildSrc`, and `*.init.gradle.kts` files. Do not add or edit a Groovy DSL Gradle file (`*.gradle`), except to migrate it to the Kotlin DSL. The rule covers build scripts only: Groovy stays a test language (the Spock specs and the Groovy example suite). `.github/scripts/check-gradle-dsl.py` enforces it.

## Testing rules

- Never write unit tests after writing the code.
- Highly prefer E2E (or property-based, expect or real-DB) tests as the primary mechanism. Use them to verify complex features. At the end of an E2E test, produce a verifiable and repeatable artifact.
- If you must test a system in isolation, first write down all the ways it could fail, then write the code.
- Prefer tests that protect observable behavior, invariants, or independent contracts over implementation details.
- Turn recurring mistakes into architecture changes, types, or lints first; tests second.
- For critical paths (auth, permissions, secrets, money, data loss, races, migrations, security, legal, protocol boundaries, performance budgets), keep strong coverage. Prefer human-defined oracles or property tests where practical.
- When converting past bugs, turn them into property tests, expect tests, or formal models that replay the original defect.

## Pull requests

- Branch from `1.0.x`. A change that applies to both lines goes to `1.0.x` first and is then ported to `2.0.x` (see the branch model in MAINTAINING.md). Commit with `git commit -s` (DCO sign-off on every commit); commits without it cannot be accepted.
- Title: conventional commit (`feat:`, `fix:`, `docs:`, `build:`, `ci:`, `perf:`, `test:`, `chore:`). It becomes the squash
  commit message.
- Body: `Closes #<issue>` for the issue the change finishes.
- Open the PR ready for review, not as a draft. Do not merge it yourself.
- Merge: squash only. Merge commits and rebase merges are disabled. Resolve every review conversation first.
- Required status check: `required checks` only. It is green when every job in its `needs:` list in `gradle.yml`
  succeeded, except that a failed or timed-out (cancelled) `dependency-cache` job alone does not fail it (the jobs that need it run without the seed). A new job is added to that list, never to the ruleset. Every job of `gradle.yml` is gated (the native jobs
  included), has no `if:` (except `${{ !cancelled() }}` on a job that needs `dependency-cache`, plus `&& github.event_name != 'pull_request'` on the heavy jobs and the seed job) and is listed on every event; heavy jobs do their work on `merge_group`, `push` and `workflow_dispatch`, and a `pull_request` skips them by a job-level `if:` that takes no runner, with `required checks` accepting exactly those skips there (the pull request run is light: `actionlint`, the consumer-name guard, `fast check` and, for a guide change, `docs` work, and `MAINTAINING.md` has the list and the trade-off); `.github/scripts/check-gate.py` (the
  `actionlint` job) fails otherwise, and a new job is put on its list of the light run in the same change. No other workflow may run on a push to a branch: the canary and the start-up benchmark
  are scheduled or manual and never gate. The rulesets do not require the branch to be up to date with `1.0.x`: a PR is tested
  on the merge with the `1.0.x` of the start of its run, and updating the branch is optional. Merges go through the merge queue (`gh pr merge <n> --squash`),
  which runs every job and every leg (floor and ceiling included) before the squash, so a failure that only a heavy job shows (native, floor, ceiling, JDK 17 or 21, a corpus, the sample builds) first shows in the queue run and removes the PR from the queue: run the table's command for what you changed before you queue it, or start a manual run on your branch (`gh workflow run gradle.yml --ref <branch>`); the PR body is the squash commit message. If `1.0.x` goes red after a merge, fix it or revert the offending merge promptly.
- No admin bypass: a red, cancelled or pending check blocks the merge.

## Model routing

Use the cheapest model that can do the task well. Small or mechanical changes need only a small model. Core-logic
changes of medium size or larger, and the review that gates them, need a stronger one. Design questions that need a
decision are escalated to the strongest model, and its answer is followed. Decision issues are decided by the repository maintainers; an AI agent that needs a decision asks the strongest available model, records the outcome in the issue and follows it; a maintainer can overrule it at any time.

If an issue carries a `model:` label, it names the model the maintainers chose for that issue; follow it.

## Claude Code

`CLAUDE.md` imports this file (`@AGENTS.md`), so Claude Code reads these rules.
