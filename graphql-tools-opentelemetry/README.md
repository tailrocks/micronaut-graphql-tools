# micronaut-graphql-tools-opentelemetry

Gradle project `:micronaut-graphql-tools-opentelemetry`, folder `graphql-tools-opentelemetry/`, artifact
`io.micronaut.graphql.tools:micronaut-graphql-tools-opentelemetry`.

## Purpose

Request and field spans with OpenTelemetry for the GraphQL executions of the library, built on the conventions of Micronaut
Tracing. Add the module and an `OpenTelemetry` bean (Micronaut Tracing provides it) and the spans appear. When the application has
`graphql-tools-client` and Micronaut Tracing's OpenTelemetry HTTP client integration, the HTTP client instrumenter adds GraphQL
operation attributes to outbound HTTP spans.
OpenTelemetry is not a dependency of the module: it compiles against `micronaut-tracing-opentelemetry` from its version catalog,
`compileOnly`. The metrics are in the sibling module `graphql-tools-micrometer`.

## Responsibility

- One `GraphQLRequestObserver` bean (internal implementation, the public type is from `graphql-tools`) that starts the request span. The library has exactly one
  `Instrumentation` bean for all observers, so the module adds nothing to the chain by itself and nothing per field.
- One span for each request, made with the OpenTelemetry `Instrumenter` API: named after the operation type, with the
  OpenTelemetry GraphQL attributes, and current in the propagated context so that the spans of resolvers are its children.
- `AttributesExtractor` and `SpanNameExtractor` beans of an application, declared for `GraphQLServerRequest`, add attributes to the request span and replace its name.
- A qualified `AttributesExtractor` adds GraphQL operation attributes when Micronaut Tracing's HTTP client instrumenter starts an
  outbound client span.
- One `BatchObserver` bean (`@Internal`, from `graphql-tools`) that starts a span named after the loader for each DataLoader batch, a
  child of the request span and current while the batch runs. It is off unless `micronaut.graphql.tools.execution.data-loader-timing` is true.
- The field-wrapping classes, which live only in this module: spans for the fields that `micronaut.graphql.tools.tracing.fields`
  selects, decided once at startup by a `GraphQLFieldFetcherDecorator`. A property read and a subscription field never get a span.
- The configuration under `micronaut.graphql.tools.tracing`: `enabled`, `fields` and `add-operation-name-to-span-name`.
- Per-resolver spans are `@NewSpan`, `@ContinueSpan` and `@SpanTag` on the resolver methods, which the module documents and
  tests but does not reimplement.

Not in this module: the `Instrumentation` bean and the observer interface. Those are in `graphql-tools`.

## Packages

Each package has a `package-info.java`. See the [API map](../CONTRIBUTING.md#api-map).

| Package | Audience | Holds |
| --- | --- | --- |
| `io.micronaut.graphql.tools.opentelemetry` | Public API | `GraphQLServerRequest` (experimental): the request that the extractors of the request span receive |
| `io.micronaut.graphql.tools.opentelemetry.internal` | Internal | The request span observer, the field span decorator and the wrapper that traces one, the propagated context element and the configuration class |

## Who uses it

Applications that use `micronaut-graphql-tools` and want request and field spans.

## Public and internal

- `GraphQLServerRequest` (experimental) is the one public type: the type that an application declares its extractor beans for.
  Every class under `io.micronaut.graphql.tools.opentelemetry.internal` is `@Internal`. Do not use it from application code.
- The configuration keys and the span layout are documented in the guide page on observability
  (`src/main/docs/guide/observability.adoc`).

## Relation to other modules

- Compiles against `graphql-tools` (`compileOnly`: an application declares the server itself, so that one with only the client
  starts without a schema; `checkNoServer` and `testWithoutServer` guard that), and optionally `graphql-tools-client` (`compileOnly`). Micronaut Tracing (which brings
  OpenTelemetry) is `compileOnly`. It does not depend on `graphql-tools-micrometer`, which is a test dependency only, to test both
  modules together.
- Tests, but does not implement, the trace propagation of a client from the builder (`BuilderClientPropagationSpec`): the code is in
  `graphql-tools-client`, which needs only the OpenTelemetry API, and the spec here checks a call through a real server span.
- The test suites (`test-suite-java`, `-kotlin`, `-groovy`) depend on it and test the spans from the schema to the span
  exporter, on the JVM and, for Java and Kotlin, as a native binary.
- `graphql-tools-bom` manages its version. `test-suite-benchmarks` measures the per-field cost of a request with the module on.
- It is published to GitHub Packages with the other library modules.

## Build and test

Run from the repository root:

```
./gradlew :micronaut-graphql-tools-opentelemetry:check
```

The module compiles with `--release 17`, so the check also runs on JDK 17. The Spock specs in `src/test/groovy` cover request and
selected-field spans, GraphQL attributes on named and anonymous real HTTP client spans, and caller-span safety when the HTTP path is
excluded. Other tests cover `@NewSpan` resolvers and the HTTP server span as the parent. They also test the beans created with each
module alone and with both modules (exactly one `Instrumentation`) and check the architecture rules. `DocsPageSpec` reads
`src/main/docs/guide/observability.adoc` and fails when the page and the keys disagree.
