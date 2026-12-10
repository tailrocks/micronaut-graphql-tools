# test-suite-codegen-java-bean

Gradle project `:test-suite-codegen-java-bean`, folder `test-suite-codegen-java-bean/`. Not published.

## Purpose

The proof that generated mutable beans bind end to end with no hand-written glue. It is `test-suite-codegen-java` with the generator option
`modelStyle=BEAN`: the same schema, and an application whose contracts and models are the output of the code generator (written by the internal
`GenerateServerCode` build task and compiled with this module). The object models are final `@Introspected` classes with getters and setters;
the inputs stay records unless `inputStyle=BEAN` (the consumer-style test uses it).

## Responsibility

- `config/codegen-suites/resources/graphql/schema.graphqls`: the sample schema of `test-suite-codegen-java` (an object, an interface, two unions, an enum,
  inputs, a resolver field, a field with arguments, a custom scalar, a marker directive that selects an open interface type, a subscription).
- `src/main/java/example/library`: the application. It only implements the generated contracts, builds and reads the models through their
  setters and getters, and has one hand-written class (`NoteEntity`) that implements the open interface type through `getX()` accessors.
- `src/test/java/example/library`: `GeneratedBindingTest` starts the application in strict mode and runs a query for each artifact kind, and
  checks by reflection that a model is a mutable bean and that a resolver field is not a property; `GeneratedManifestTest` compares the startup
  binding manifest with `src/test/resources/manifest/binding-manifest.txt`.
- Generator options of the suite: `packageName=example.generated`, `modelStyle=BEAN`, `interfaceTypes=@open`, `inputOmission=ARGUMENT_VALUE`,
  `resolverFields=Book.summary`.

## Who uses it

Nobody: it is a test suite.

## Public and internal

Nothing is public. The module is not published.

## Relation to other modules

It depends on `micronaut-graphql-tools`, `micronaut-graphql-tools-scalars` and the processor, and on `micronaut-graphql-tools-codegen` for the
generator.

## Build and test

`./gradlew :test-suite-codegen-java-bean:test` and `./gradlew :test-suite-codegen-java-bean:nativeTest` (Oracle GraalVM 25, about 5 GB; the `native` job of CI runs it). The suite generates `rootContracts=PER_TYPE` and `typeContracts=PER_FIELD`, the grouping that `test-suite-codegen-java` does not cover. The module runs in every leg of `./gradlew build`. `-Pmanifest.update` rewrites the golden
binding manifest.
