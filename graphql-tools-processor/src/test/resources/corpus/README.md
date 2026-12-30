# The binding corpus

A directory of small cases. Each case says, as data, whether a schema binds to a set of resolver sources and, if it does
not, which findings (code, coordinate, schema location) the startup reports. Features and fixes are mostly new data: the
runner (`io.micronaut.graphql.tools.corpus`, in the test sources of this module) does not change when a case is added.
Issue #142.

## A case

```
<category>/<case>/
  case.properties            description=...  tags=lang:all,area:...  environments=  runtime.without=<jar name prefixes>  message-contains=<text>  message-once=<text>  startup-phase=context.start|lookup  message-absent=<text>  config.<key>=<value>  compile.processor=absent  compile.unchecked-schema-dirs=none  compile.unchecked-impossible=<reason>
  schema.graphqls            one or more *.graphqls files (merged into one TypeDefinitionRegistry)
  execution.graphql          optional query to run after a successful startup
  java/example/*.java        sources per language; a language directory is a language the case covers
  groovy/example/*.groovy
  kotlin/example/*.kt
  expected/
    runtime.txt              required. `ok`, or the sorted findings of the startup
    compile.txt              optional. `ok`, or the sorted findings of the compile-time checks
    manifest.txt             optional. The binding manifest of a bound startup, without its `#` header lines
    execution.json           optional result expected from `execution.graphql`
    <lang>/<file>            overrides an expected file for one language
```

A finding line is `<code> <coordinate> <schema-file>:<line>:<col>` (`-` where there is no location). The code is a code of the
registry in `graphql-tools-binding` (`BindingCode`, #237): the check name for a strict-mode check (`unbound-resolver-method`,
`root-method-several-operations`, `unbound-enum-constant`, `unmapped-input-property`, `unused-dictionary-entry`,
`interface-read-through-implementation`, `unreachable-type`, `unreachable-value-type`, `unwired-directive`) and the code of the
exception for the other failures (`field-not-bound`, `argument-mismatch`, ...). The coordinate is the schema coordinate (`Query.book`, `Book.isbn`) where the finding has
one, and the Java member (`example.Query#stray(java.lang.String)`) or the schema type name where it has not. Parity is
defined at the default severities. The cases under `severity/` run each of the ten checks at `fail` (with
`strict=false`, so an explicit entry is seen to win), `warn` and `ignore` (`config.micronaut.graphql.tools.checks.<code>`); a `warn`
case lists the `!` line in `manifest.txt`, an `ignore` case has none. Their `compile.txt` is the one of the default severity: the
compile-time check does not read the severity settings, so a `warn` or `ignore` case of a compile-time code still has the
compile finding, and the soundness check is made on the `fail` case.

A language directory that holds `module-<name>/` directories instead of packages is a case whose sources are several compilations, as a
build with several modules has them (Java and Groovy; the cases are under `modules/`). The modules are compiled in name order, each
with the output of the modules before it on its classpath, and the schema directory of every compilation is the case's schema. Each
compilation is checked on its own and the findings of all of them are the verdict of `compile.txt`: a module with a finding does
not hide the findings of the next one, because the checked compilation of a module sees the unchecked output of the modules before
it. The startup runs with every module on the classpath. A language directory holds either packages or modules, never both.

A `kotlin/` directory may also hold `.java` files: they are the Java classes of a module that mixes both languages (Kotlin leg only; the batch compiles them with `compileJava` after Kotlin, and `guard/hand-written-java-under-ksp` is the case).

A case whose verdict does not depend on the source language (arity, wrapper rejection, option parsing, schema discovery, coordinate lookup) has a `java/` directory only, plus one smoke case per category with all three; a case that exists for a language-specific bug, a fix or an issue keeps every language. A case whose directory or expected output was added or changed by a fix commit, or by any commit whose subject or body references a bug-labelled issue (`type: bug`), keeps every language copy and `lang:all`, whatever its verdict; list the commits with `git log --follow --format=%B -- <file>` over every file of the case and keep the case when a `fix` subject or such a reference appears. Case names are the relative paths. `tags` are free `key:value` words; `lang:all` means the case has a Java, a Groovy and
a Kotlin directory. `config.<key>` is runtime configuration (`config.micronaut.graphql.tools.strict=false`); the checks-on compilation also gets
`config.micronaut.graphql.tools.resolver-accessor-prefixes` as the visitor option `micronaut.graphql.tools.processor.resolver.accessor.prefixes`.

A case that says `compile.unchecked-schema-dirs=none` compiles its checks-off build (the one the startup judges) without the schema directories. A failure that `checks=false` cannot switch off (`hand-written-guard-not-declared`) is reported by every build that has the schema, whatever `checks` says, so the escape hatch that must compile the sources is a build without the schema; the startup still reports the finding. The checked build keeps the schema, and `compile.option.micronaut.graphql.tools.processor.checks=false` there shows that the setting does not switch the failure off.

A case that says `compile.unchecked-impossible=<reason>` has no escape hatch: no build of its sources compiles with `checks=false`, so there is nothing to start and no `expected/runtime.txt` (one is a problem). The value is an allow-list of reasons, each with the error that the unchecked build fails with; today the only one is `ksp-repeated-declaration` (a Kotlin class that inherits one property from two `@Introspected` interfaces: the processor reports `hand-written-repeated-declaration`, and without that check Micronaut's introspection writer under KSP fails with `ClassFormatError: Duplicate method name`, micronaut-core#12262). It belongs to the case `exception/<reason>` only. The runner asserts that the unchecked build fails with the error of the reason (a build that compiles, or fails with another error, fails the case) and compares the checked compilation with `expected/compile.txt`, which must report that error; the soundness and completeness rules have no startup verdict to compare and do not apply. A new reason needs an entry in `CorpusCase.UNCHECKED_IMPOSSIBLE_REASONS` and a reviewed justification, because the first compilation of every other case has to succeed.

A case that says `compile.processor=absent` is compiled without the processor on the compiler path, as a build that never registered it: Java and Groovy compile in a class loader whose class path has no output of the processor module, and the Kotlin batch leaves the visitor out of the unchecked subproject and builds no checked one. Such a case has no compile-time verdict (`expected/compile.txt` is a layout problem), and its `runtime.txt` is what the startup says about classes that the build did not record (`marker/no-processor-type-resolver`, `marker/no-processor-root-markers`).

`execution.graphql` contains one operation. The runner sends it to the started GraphQL instance. `expected/execution.json` contains the JSON object returned by `ExecutionResult.toSpecification()`. The runner compares parsed JSON values. Object key order does not matter. Array order does. The parser accepts at most 128 nested object or array levels and reports deeper documents with a nesting-depth error. A query and its expected result must appear together. Use `expected/<lang>/execution.json` when one language returns a different result.

`message-contains` checks a startup failure message. Each nonblank line in its value must appear literally in that message; leading and trailing spaces are significant. Use the Java properties escape `\ ` to include a leading or trailing space, and `\n` to require multiple fragments. Blank or whitespace-only lines are ignored. Cases without the property skip this check.

`message-once` has the same syntax, but each fragment must occur exactly once in the startup failure message. Use it to guard against a duplicated line.

`startup-phase` (optional) names where the startup failure is thrown. `context.start` means the failure is thrown by `ApplicationContext.start()` itself (the binding ran while the context started); it does not mean `eager-init`, the cause can be any binding failure. `lookup` means it is thrown later, by `getBean`, a GraphQL execution or the manifest read. Absent means either. The case must expect a binding failure in `expected/runtime.txt`: a `startup-phase` on a case that binds is a case problem, reported when the corpus is loaded. The runner reads the phase of the failure from `CorpusStartup`, so it applies to the Java leg and to the post-compile leg alike.

`message-absent` has the same syntax, but no fragment may occur in the startup failure message (a startup that does not fail has no message and fails the check). Use it to guard against a malformed or doubled line.

`corpusUpdate` writes the result of `execution.graphql` to `expected/execution.json`, so it can create a missing result or replace invalid JSON or invalid UTF-8. It validates the serialized result before writing any golden. The query must be present and startup must bind. `message-contains`, `message-once` and `message-absent` are input assertions and must match during an update; it is never regenerated.

## What the runner asserts

Per case and language, Java and Groovy are compiled in process (javax.tools; the Groovy compiler with Micronaut's AST
transformation) as part of `test` on the default graphql-java leg, on JDK 25 (the floor and ceiling legs skip `BindingCorpusSpec`), with Micronaut's processing only. Every case is compiled **twice**, as a build would:

- **checks off** (`micronaut.graphql.tools.processor.checks=false`, the escape hatch): the sources must compile, whatever the
  case says, because a failing case is a case whose startup or compile-time checks fail, not one whose Java is broken. The
  result is started through the real application context (`RuntimeBinder`).
- **checks on** (the schema files of the case are the schema directory of the visitor): `VisitorCompileTimeBinder` reads the
  errors and the warnings of the compiler as findings. This compilation must fail exactly when `expected/compile.txt` lists an
  error, and report nothing else.

Java and Groovy are compiled without `-parameters` (Java) and without `parameters` (Groovy), so a case shows that a method declared in the
sources binds by the name of its source (the cases under `argument/`, #15). The one thing that needs a flag, a method inherited from a class
file without parameter names, is `ParameterNamesSpec` (a class file cannot be a case).

1. The checks-off compilation succeeds.
2. The startup verdict equals `expected/runtime.txt`.
3. The binding manifest of a bound startup equals `expected/manifest.txt`, where there is one.
4. When `execution.graphql` is present, the GraphQL result equals `expected/execution.json`.
5. When `message-contains` is present, every configured fragment occurs in the startup failure message; when `message-once` is present, every configured fragment occurs exactly once; when `message-absent` is present, no configured fragment occurs.
6. Where the compile-time backend exists (Java, Groovy and Kotlin under KSP2): the findings of the checks-on compilation equal `expected/compile.txt`.
7. Soundness: every compile **error** is a startup finding with the same code and coordinate. A false compile error is a
   bug. Only the documented exceptions below excuse one.
8. Completeness: a startup finding of a per-class code (the five parity codes and the per-class failures, see `Parity`)
   that the compile side does not report is a gap, and must be listed in `corpus-divergences.txt`. A whole-program finding
   (field not bound, reachability, ambiguity, the dictionary, customizers) is not a gap: the compile side cannot see it, and
   the case records `compile.txt` as `ok`.

A Kotlin `internal` method compiles to the JVM name `name$<module>`. The visitor reports that JVM name, exactly as the startup does, so
the soundness rule compares one name (option (b) of #439: the product keeps one name, and the harness gives the two subprojects of a Kotlin
case, the checked and the unchecked one, the same module name, the project name of the case, in `KotlinBatchCompiler`). A coordinate in a
`compile.txt` or `runtime.txt` therefore carries the module of its case, as in `strict/kotlin-internal-method`. No normalizing rule strips the
suffix, so a real difference between the two sides still shows. An internal method never binds a field by its Kotlin name, because the name
it carries is another one: `strict/kotlin-internal-method-field` has an `internal fun` named like a field that a public method binds, and both sides report the
internal method as unbound under its JVM name. `KotlinCorpusSpec` asserts that the two verdicts of both cases carry the same JVM name.

A compile line that starts with `warning ` is a warning of the compiler, not an error: the build passes. A check that cannot
prove its fact from one class reports it so (`class-not-introspected`: another class can make a class introspected with
`@Introspected(classes)` or `(packages)`, and so can a dependency, which a visitor that looks at one class cannot see). A warning is
outside the soundness rule, and for the completeness rule it counts as the compile side having reported the finding.

A note (a javac `NOTE` on the element of the finding, which a build does not fail on, even with `-Werror`) is a line of `compile.txt` that starts
with `note `, in the form of a warning line (`note <code> <coordinate> <location>`), and it is asserted like a warning: it is outside the
soundness rule, and it counts as the compile side having reported the finding for the completeness rule (an interface contract method that
binds no field of its interface is one: `precedence/interface-node-resolver-implementation-only-field`). The notes that carry no
finding, such as the summary of the visitor, are not lines of `compile.txt`. Java reads them from the compiler's diagnostics, Groovy from the `Note: ` lines of its standard output, and Kotlin from the `i: [ksp]` lines of the
build (KSP prints them at the `--info` level, which the Kotlin batch runs with).

Soundness and completeness are also asserted on the recorded `compile.txt` and `runtime.txt` of every case, so they hold for a
language whose backend does not run in the same task (Kotlin runs in `corpusKotlin`).
The codes that a case relaxes at startup (the strict checks for
`config.micronaut.graphql.tools.strict=false`, the code of a `config.micronaut.graphql.tools.checks.<code>` that is `warn` or `ignore`)
are outside the soundness rule: the compile error cannot be relaxed at startup. Every other finding of the case is compared.

Structure is checked too (`BindingCorpusSpec`, "the corpus is well formed"): an orphan or stale file, an override equal to
its base, an override that no line of `corpus-language-differences.txt` explains, an unsorted or malformed verdict, a missing `runtime.txt`, an unknown property, a directory without a case.

## The divergence list

`corpus-divergences.txt` holds `max-entries: N` and one line `<case> <java|groovy|kotlin|all> <code> <coordinate>` per
known completeness gap. The ceiling must equal the number of entries, so a removed entry forces it down and a new entry shows
as a raised ceiling in the review. An entry that no longer diverges (the finding is gone from `runtime.txt`, or `compile.txt`
reports it) is stale and fails. The list may only shrink.

## The soundness exceptions

`corpus-soundness-exceptions.txt` holds `max-entries: N` and one line `<case> <java|groovy|kotlin|all> <code> <coordinate> <reason>`
per compile error that the startup does not report with the same code and coordinate on purpose. They are the cases where the
premise of the soundness rule (the class is an enabled bean, the startup binds what the compile time judged) does not hold, and each has a
case under `exception/` that shows it:

| reason | what the startup does instead |
|---|---|
| `two-classes-one-root-field` | reports the ambiguity of the field and judges no argument of either class |
| `customizer-claimed-field` | binds no method to a field that a `GraphQLRuntimeWiringCustomizer` claims (`unbound-resolver-method` with strict on, nothing with strict off) |
| `runtime-exception-first` | binding the field throws before the argument rule (a singleton resolver that cannot be created): `unexpected-binding-error` |
| `other-class-binding-failure` | stops at a binding failure of another class before the strict checks of this one |
| `kotlin-nullability` | reports nothing: the nullability of a Kotlin type is compile-time metadata (`kotlin-nullability-mismatch`) |
| `conflicting-class-mapping` | reports `mapping-conflict` when two classes bind one input type or enum to different Java classes, before the strict checks |
| `dictionary-member-wins` | lets a `SchemaMappingDictionary` entry name the class of a union member or interface implementation that `@GraphQLType(name)` maps to a disjoint class: the member binds and nothing is reported (`incorrect-member-mapping`); the visitor cannot see the dictionary |
| `dictionary-entry-wins` | lets a `SchemaMappingDictionary` entry win over two classes that match one object type by name (`ambiguous-type-class`); the visitor cannot see the dictionary |
| `dictionary-class-wins` | lets a `SchemaMappingDictionary` entry map an object type to a guarded class while an unrelated Kotlin class named like the type implements a guarded interface without declaring the guard: the class is never bound and nothing is reported (`hand-written-guard-not-declared`); the visitor matches by name and cannot see the dictionary |
| `ksp-repeated-declaration` | does nothing: no build of the sources compiles with the checks off, so there is no startup to judge (`compile.unchecked-impossible`; `hand-written-repeated-declaration` is a KSP-only compile error) |

The ceiling must equal the number of entries, so a new exception shows as a raised ceiling in the review. An entry is stale and
fails when the compile side no longer reports the error or the startup reports it now, an unknown reason fails, and an exception
excuses one finding of one case and language, never another finding of the case (`ParitySpec`). Every reason has an entry, on the case `exception/<reason>`. A
false compile error that fits none of the reasons is a bug in the visitor.

The `@Introspected(classes)` or `(packages)` that another class declares is not on this list: it would be a compile error where
the startup passes, so the check is a warning instead (`input/introspected-elsewhere` shows the startup passing and the
compile time silent; `input/class-not-introspected` shows both sides for a class that nothing introspects).

## Adding a case

1. Create the directory with `case.properties`, the schema and the sources (copy a neighbour). `expected/` may start with
   an empty `runtime.txt`.
2. `./gradlew :micronaut-graphql-tools-processor:corpusUpdate` records `expected/runtime.txt` (and `manifest.txt` if the file
   exists, even empty) and, for Java and Groovy, `expected/compile.txt` from the checks-on compilation. A Kotlin case writes
   `expected/compile.txt` by hand from the rule set (only per-class checks and failures, `ok` where the finding is whole-program).
3. Read the diff: it is the review. Check each verdict against what the case is meant to show.
4. `./gradlew :micronaut-graphql-tools-processor:test --tests '*BindingCorpusSpec*'` must pass (the cases are dealt to four classes, `BindingCorpusSpec` and `BindingCorpusSpec2` to `BindingCorpusSpec4`, that run in parallel forks; a case has the same test name whichever fork runs it, and the compilers share one JVM's system properties, so a case never runs beside another in the same JVM). `-Pcorpus.only` runs the selection in every one of the four classes. `-Pcorpus.only='<regex>'` runs
   only the cases whose name matches it (for example `-Pcorpus.only='input/.*'`), for writing a case; CI runs them all.

Updating after a behaviour change is the same task (`-Pcorpus.update` on `test` does the same). The diff of the expected
files is what the pull request is reviewed on. The task never raises the divergence ceiling or the exception ceiling: a compile error
that the startup does not report fails the corpus until it is fixed or carries a documented reason.

## Time

Each run writes the time per case and language to `build/corpus/timings.txt`. A Java case takes about two to three seconds
(javac with Micronaut's processors, plus an application context), a Groovy case about the same.

## Kotlin

Kotlin cases run as one batched Gradle TestKit build with the production toolchain (Kotlin and KSP2 of the root build), not in
process: `KotlinCorpusSpec`, the task `corpusKotlin`. Cases with a `kotlin/` directory take part, and they are the `lang:all` cases.
Each case is two subprojects, as it is two compilations for Java and Groovy:

- the unchecked one has the visitor on the `ksp` path with `checks=false`; its classes are started and judged against `runtime.txt`;
- the checked one runs `kspKotlin` only, with the schema files of the case as `micronaut.graphql.tools.processor.schema.dirs`; its
  `e: [ksp] [code] coordinate` errors and `w: [ksp]` warnings, with the schema location of the message, are compared with
  `compile.txt`, and then with `runtime.txt` by the same soundness and completeness rules.

Each case is judged twice, `[kotlin]` and `[post-compile kotlin]`, and both start the same compiled classes with the same
configuration. The two passes share the result of that one startup (`StartupCache`): whichever runs first starts the application,
the other reads a copy of the result. The key is a digest of every input of the startup (the options, the environments, the schema
files, the content of the compiled classes, the class path), so a case that differs in any of them starts again; a startup that
throws is never kept; each pass still compares the result with its own expectations, and the post-compile pass still compares its
own verifier result with it. Each startup keeps its own class loader and context, which are closed when it ends.

The verdict files are shared by the three languages. A file under `expected/<lang>/` says that one language differs; it fails the
corpus unless `corpus-language-differences.txt` lists it (`<case> <lang> <file> <reason>`). That list has one entry and may only shrink.
A completeness gap of one language goes in `corpus-divergences.txt` with the language in the second column.

Adding a Kotlin case is adding a `kotlin/` directory (and the tag `lang:all`, with a `java/` and a `groovy/` directory next to it);
`./gradlew :micronaut-graphql-tools-processor:corpusKotlin` runs it (network needed), and `-Pcorpus.update` with it records what
the Kotlin run says. `-Pcorpus.kotlin.processor=kapt` runs the cases tagged `lang:all` or `kapt:yes` under kapt; the canary workflow does it every night. A kapt stub holds less nullability than KSP reads, so a case tagged `kapt:yes` may record `expected/compile.kapt.txt`, the findings under kapt where they differ from `compile.txt`. A case tagged `kapt:only` runs under kapt alone: it holds a behavior of the kapt stubs that KSP does not have, so KSP does not build it. In CI, the
job `kotlin corpus` runs `corpusKotlin` in three legs (`-Pcorpus.kotlin.shard=<n>/3`, a third of the Kotlin cases each, dealt by name; the property is a local aid too: `-Pcorpus.kotlin.shard=2/3` runs one third), and it is a gated check. A new case needs no list: the deal reads the case names, and `CorpusSliceSpec` checks that every case is in exactly one leg. The post-compile parity run (`postCompileCorpusTest`) is split the same way, in two legs (`-Pcorpus.post-compile.shard=<n>/2`).

Kotlin compilation is the cost of the corpus. The batch builds `2 x N` subprojects with `--parallel`; the measurements of 23 cases are
in the pull request that added the checked variant (the Gradle build took 40 s unchecked only and 45 s with the checked variant on a
10-core machine, 50 to 80 s under kapt). The budget is 8 minutes (`corpus.kotlin.budget-seconds`, 480 s by default); over it, a `kotlin:pr` tag would
select the subset for pull requests and the nightly run would keep all of them. The nightly kapt run takes longer and passes `-Pcorpus.kotlin.budget-seconds=2400`. Under kapt, Gradle runs the annotation processing
in a process of its own (`kapt.workers.isolation=process`), because javac copies a `micronaut.*` option into the system properties of
its JVM and a later compilation in the same JVM would read the first value.

## Drift mutations

The drift mutation tests (issue #89) check the promise that any change that desynchronises the schema and the code fails, and that a change
that only rewrites the schema does not. The mutator (`SchemaMutator`) changes the SDL of a corpus case and nothing else; the runner
(`DriftMutationRunner`, `DriftMutationSpec`) takes as a base every Java or Groovy case that binds cleanly at startup and at compile
time, compiles its sources once, and for each mutant restarts the application on those classes with the mutated schema and runs the
checked compilation (the compile-time check reads the schema directory, so it compiles again).

| mutant | kind | the verdict |
|---|---|---|
| `rename-field` | breaking | the startup fails and a finding names the field or the method; the compile-time check reports no error about another element |
| `toggle-nullability`, `change-list-wrapping`, `retype-scalar` (on a field, an argument, an input field) | breaking | the same |
| `drop-enum-value`, `add-unmapped-input-property` | breaking | the same |
| `move-field-to-extension`, `reorder-arguments` | equivalent | the startup binds, the binding manifest and the introspection are the same as the unchanged case's, the compile-time check passes |
| `shuffle-definitions`, `extensions-first`, `shuffle-files`, `shuffle-across-files` | equivalent | the same |

A breaking mutant of an element that the unchanged case does not bind (an unreachable type, an ignored method) is skipped: it is no drift.
A breaking `change-list-wrapping` or `retype-scalar` mutant is also skipped when its field is claimed by a `GraphQLRuntimeWiringCustomizer` or its method returns `java.lang.Void`, because the manifest then has no Java value type to compare with the schema.
A mutant whose schema is not a valid schema is counted as invalid. A breaking mutant that the startup binds is reported as a bug, and so is a
startup finding of a per-class code that the compile-time check misses ([Parity](#what-the-runner-asserts) completeness). The manifest is
compared with the arguments of each field in alphabetical order, because it prints the field as the schema writes it and the arguments bind by
name. The "responses" of an equivalent mutant are the answer of the introspection query, with every list of named elements sorted: the corpus has no
data queries.

`corpus-mutation-gaps.txt` lists the kinds of breaking mutant that the binders let through, with the category (`silent`, `unnamed`,
`compile-missed`, `compile-extra`), the language and the reason. `max-entries: N` is the ceiling and must equal the number of lines; a line
that no mutant of a full run falls under is stale and fails, so the list may only shrink.

```
./gradlew :micronaut-graphql-tools-processor:test --tests '*DriftMutationSpec'          # a sample: whole cases up to 100 mutants
./gradlew :micronaut-graphql-tools-processor:corpusMutation                              # every mutant, and the check of the list of gaps
./gradlew :micronaut-graphql-tools-processor:corpusMutation -Pmutation.seed=7 -Pmutation.limit=300 -Pcorpus.only='input/.*'
```

`-Pmutation.seed` (default 89) seeds the choice of the sampled cases and the shuffles, and `-Pmutation.limit` is the size of the sample (`0`
is every mutant; the default for `test` is 100, and for `corpusMutation` 0). The time per mutant is in `build/corpus/mutations.txt`, with
its outcome (`ok`, `FAIL`, `invalid`, `skipped`). Time budget: a mutant takes about 0.7 s, so the sample takes about a minute and the full run
(4,717 mutants on seed 89) about an hour (an hour and a half on a CI runner), which is why it runs nightly in the canary workflow and not in `test`. The task `corpusMutation` has a limit of 120 minutes of its own, where the other test tasks have 55, and the canary job 135. Like the corpus, it runs on
the default graphql-java leg only.
