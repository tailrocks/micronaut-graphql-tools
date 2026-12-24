# micronaut-graphql-tools-micrometer

Gradle project `:micronaut-graphql-tools-micrometer`, folder `graphql-tools-micrometer/`, artifact
`io.micronaut.graphql.tools:micronaut-graphql-tools-micrometer`.

## Purpose

Request metrics with Micrometer for the GraphQL executions of the library, built on the conventions of Micronaut Micrometer.
Add the module and a `MeterRegistry` bean (Micronaut Micrometer provides it) and the metrics appear. When the application also
has `graphql-tools-client`, the module records dispatched HTTP query and mutation requests. It compiles against
`micronaut-micrometer-core` from its version catalog, `compileOnly`; Micrometer is not a dependency of the module. The spans are
in the sibling module
`graphql-tools-opentelemetry`.

## Responsibility

- One `GraphQLRequestObserver` bean (an internal implementation of the public observer type of `graphql-tools`) that records server
  metrics, and one `GraphQLClientObserver` bean (an internal implementation of the public observer type of `graphql-tools-client`)
  when that module is present.
- The `graphql.request` server timer and the `graphql.client.requests` timer for dispatched HTTP queries and mutations, both
  tagged by operation name (capped, with `other` and `anonymous`) and outcome. The client timer is also tagged by operation type. `GraphQLMeterTags` beans of an application add tags to the server timer. The DataLoader counters
  (`graphql.dataloader.batches`, `.batch.keys`) and the batch timer `graphql.dataloader.batch.duration` (tags `loader` and `outcome`; one `BatchObserver` bean, `@Internal`, off unless `micronaut.graphql.tools.execution.data-loader-timing` is true) are guarded by `@RequiresMetrics` and
  `micronaut.metrics.binders.graphql.enabled`.
- One `GraphQLSharedLoaderListener` bean (`@Internal`) that counts the lookups (`graphql.dataloader.cache.lookups`, tags `loader` and
  `result`: `hit`, `join`, `miss`) and the evictions (`graphql.dataloader.cache.evictions`, tags `loader` and `cause`: `size`,
  `expired`) of the caches that executions share for a batch loader. It registers the counters of a loader on its first report; later reports
  read a map and increment. `micronaut.metrics.binders.graphql.shared-cache.enabled` turns it off.
- The configuration: `micronaut.metrics.binders.graphql.enabled`, `.max-operations` and `.shared-cache.enabled`.
- A timer for one resolver is `@Timed` on the method, which the module documents and tests but does not reimplement.

Not in this module: the `Instrumentation` bean and the server observer interface, and the DataLoader statistics switch
(`micronaut.graphql.tools.execution.data-loader-statistics`). Those are in `graphql-tools`. No class here wraps a data fetcher.

## Packages

Each package has a `package-info.java`. See the [API map](../CONTRIBUTING.md#api-map).

| Package | Audience | Holds |
| --- | --- | --- |
| `io.micronaut.graphql.tools.micrometer` | Public API | `GraphQLMetrics`: the meter names and tags; `GraphQLMeterTags` (experimental): the tags that an application adds to the request timer |
| `...micrometer.internal` | Internal | The observer, the cap on operation names and the configuration class |

## Who uses it

Applications that use `micronaut-graphql-tools` and want request metrics.

## Public and internal

- `GraphQLMetrics` names things and creates nothing. `GraphQLMeterTags` (experimental) is the one extension point: an application implements it as a bean.
- Every class under `io.micronaut.graphql.tools.micrometer.internal` is `@Internal`. Do not use it from application code.
- The configuration keys are documented in the guide page on observability (`src/main/docs/guide/observability.adoc`).

## Relation to other modules

- Compiles against `graphql-tools` (`compileOnly`: an application declares the server itself, so that one with only the client
  starts without a schema; `checkNoServer` and `testWithoutServer` guard that), and optionally `graphql-tools-client` (`compileOnly`). Micronaut Micrometer (which brings
  Micrometer) is `compileOnly`. It does not depend on `graphql-tools-opentelemetry`.
- The test suites (`test-suite-java`, `-kotlin`, `-groovy`) depend on it and test the timer from the schema to the meter
  registry, on the JVM and, for Java and Kotlin, as a native binary.
- `graphql-tools-bom` manages its version. `test-suite-benchmarks` measures the per-field cost of a request with the module on.
- It is published to GitHub Packages with the other library modules.

## Build and test

Run from the repository root:

```
./gradlew :micronaut-graphql-tools-micrometer:check
```

The module compiles with `--release 17`, so the check also runs on JDK 17. The tests are Spock specs in `src/test/groovy`: the
server and client timers and their tags, the cardinality cap (also under concurrent requests), `@Timed` resolvers, the DataLoader
counters, the beans the module creates and the architecture rules. `DocsPageSpec` reads `src/main/docs/guide/observability.adoc` and fails
when the page and the constants disagree.
