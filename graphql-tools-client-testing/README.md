# micronaut-graphql-tools-client-testing

Gradle project `:micronaut-graphql-tools-client-testing`, folder `graphql-tools-client-testing/`, artifact
`io.micronaut.graphql.tools:micronaut-graphql-tools-client-testing`.

## Purpose

The test kit of the GraphQL client: a stub GraphQL server for tests of code that calls a GraphQL server. It checks what goes
over the wire (the path, headers, cookies, operation name and variables) and how a client handles status codes, `Set-Cookie`,
slow replies, dropped connections and retries, with no `ApplicationContext`. Add it with `testImplementation`.

## Responsibility

- `GraphQLStubServer`, a server on the JDK `HttpServer` that binds a free loopback port, matches the path exactly (any other
  path answers `404`), records each request that reaches it when it arrives, and answers a `500` that names a request that no
  rule answers. A request target that the JDK HTTP parser rejects, such as `//graphql`, is answered by the JDK (`400`) and is
  not recorded.
  Reply functions run on virtual threads, so blocked replies do not hold up the server. `reset()` interrupts them,
  `stop()` gives a refused connection and `close()` is idempotent and throws no checked exception.
- `Reply` (a response with status, headers, `Set-Cookie` lines and a raw body; a dropped or truncated connection; a delay),
  `ReplyFunction`, `RequestMatcher` and `RecordedRequest` (method, path, headers by lower-case name, cookies, body and the
  parsed operation name, query, variables and extensions).
- `GraphQLStubExtension` in the `junit` package: a JUnit 5 extension that starts one server for a class or one for each test
  (a server for each test needs the default per-method lifecycle) and injects it as a parameter. JUnit is a `compileOnly`
  dependency; Spock needs no extension (`@Shared @AutoCleanup` and `reset()` in `cleanup()`).

Not in this module: fixtures that decode through an `OperationDescriptor`, assertions on an encoded request, WebSocket
subscriptions, TLS and HTTP/2.

## Packages

Each package has a `package-info.java`. See the [API map](../CONTRIBUTING.md#api-map).

| Package | Audience | Holds |
| --- | --- | --- |
| `io.micronaut.graphql.tools.client.testing` | Public API | `GraphQLStubServer`, `Reply`, `ReplyFunction`, `RequestMatcher`, `RecordedRequest` and the package-private helpers that read a request and write a reply |
| `...client.testing.junit` | Public API | `GraphQLStubExtension` |

## Who uses it

Applications and libraries that call a GraphQL server and test that code in Java, Kotlin or Groovy.

## Public and internal

- The five types of `io.micronaut.graphql.tools.client.testing` and `GraphQLStubExtension` are public.
- The helpers are package-private: a public package must not depend on an `internal` package (`ArchitectureRulesSpec`).
- The usage is in the guide page on client testing (`src/main/docs/guide/client/clientTesting.adoc`).

## Relation to other modules

- `api` on `micronaut-json-core` only, because a `JsonNode` is a member of `RecordedRequest` and a `JsonMapper` a parameter of
  the builder. No Micronaut server, no Netty, no graphql-java and no dependency on `graphql-tools-client` in the main code
  (`KitArchitectureSpec`); the tests of this module use the client to drive the stub end to end.
- The client examples of the three suites (`StubServerClientTest` in `test-suite-java`, `-kotlin` and `-groovy`) use it. It is
  test-time code, so it has no native test of its own.
- `graphql-tools-bom` manages its version. It is published to GitHub Packages with the other library modules.

## Build and test

Run from the repository root:

```
./gradlew :micronaut-graphql-tools-client-testing:check
```

The tests are Spock specs in `src/test/groovy` that drive the stub with the JDK HTTP client: the path and recording rules, the
rules and replies, the failure modes and the lifecycle, the concurrency of blocked replies, the JUnit extension (run through
the JUnit launcher on the fixture classes of `src/test/java`, which the Gradle test task excludes by the `fixture` tag), an
end-to-end spec with the real `GraphQLHttpClient`, the architecture rules and `DocsPageSpec`.
