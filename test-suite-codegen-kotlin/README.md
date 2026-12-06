# test-suite-codegen-kotlin

Gradle project `:test-suite-codegen-kotlin`, folder `test-suite-codegen-kotlin/`. Not published.

## Purpose

The Kotlin counterpart of `test-suite-codegen-java`: the proof that generated Kotlin code binds end to end with no hand-written glue. The
contracts and models of the application are the Kotlin output of the code generator, written by the internal build task `GenerateServerCode`
(`language=KOTLIN`) and compiled with this module by Kotlin with KSP2. The Micronaut processor and the compile-time checks of the library run over
the generated sources like over any other source file of the module.

## Responsibility

- `config/codegen-suites/resources/graphql/schema.graphqls`: the sample schema, the same file as the one of `test-suite-codegen-java`.
- `src/main/kotlin/example/library`: the application. It only implements the generated contracts (one class for each contract, no annotation of
  the library) and one hand-written data class for the interface type. `application.properties` lists the marker directive in
  `micronaut.graphql.tools.allow.inert-directives`.
- `src/test/kotlin/example/library`: `GeneratedBindingTest` starts the application in strict mode and runs a query for each artifact kind, including
  a boolean field whose name starts with `is`; `GeneratedManifestTest` compares the startup binding manifest with
  `src/test/resources/manifest/binding-manifest.txt`.
- `src/test/kotlin/example/guarded`: `GuardedInheritanceTest` reads the mapped security annotations from the introspection of generated models; `GeneratedInputValidationTest` validates a generated data class input with Micronaut Validation, so a constraint annotation that a directive maps (`@notBlank`, `@size`) is proven to take effect through the `get:` target.
- The manifest equals the one of `test-suite-codegen-java` except for the names of the implementation classes.
- Generator options of the suite: `language=KOTLIN`, `packageName=example.generated`, `interfaceTypes=@open`, `inputOmission=ARGUMENT_VALUE`,
  `resolverFields=Book.summary`.

## Who uses it

Nobody: it is a test suite.

## Public and internal

Nothing is public. The module is not published.

## Relation to other modules

It depends on `micronaut-graphql-tools`, `micronaut-graphql-tools-scalars` and the processor (through KSP), and on `micronaut-graphql-tools-codegen`
for the generator (the `serverCodegen` configuration).

## Build and test

`./gradlew :test-suite-codegen-kotlin:test` and `./gradlew :test-suite-codegen-kotlin:nativeTest` (Oracle GraalVM 25, about 5 GB; the `native` job of CI runs it). `-Pmanifest.update` rewrites the golden binding manifest.
