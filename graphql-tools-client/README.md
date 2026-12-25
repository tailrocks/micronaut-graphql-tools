# micronaut-graphql-tools-client

Gradle project `:micronaut-graphql-tools-client`, folder `graphql-tools-client/`, artifact
`io.micronaut.graphql.tools:micronaut-graphql-tools-client`.

## Purpose

The GraphQL client of the library for Micronaut 4: the runtime that an application uses to call a GraphQL server. The module
holds the packages, the dependencies, the check that keeps the server stack out and the annotations of the declarative client
(`@GraphQLClient`, `@GraphQLOperation` and `@GraphQLVariable`, described in the guide section Client: overview, low-level client, declarative client, compile-time checks, errors, configuration, security, testing and native image). The types of a call (request, response, error, exceptions) and the Serde codec of the wire format are here too. The low-level client, `GraphQLHttpClient`, is here: it sends a `GraphQLRequest` or an `OperationDescriptor` (the contract that the generated request classes implement: name, kind, document, hash, typed variables and decoders that need no client), reactive, `CompletableFuture` and blocking calls over the Micronaut HTTP client, an injection-point factory (`@Inject @GraphQLClient("id") GraphQLHttpClient`), the registry of clients by service id or URL (`GraphQLHttpClients`) and the named clients of `micronaut.graphql.tools.client.clients.<name>`, which share one assembler with the factory, the classification of responses, GET queries and `GraphQLSession`, a client with a cookie and header session. The low-level client of subscriptions, `GraphQLWebSocketClient`, is here too: one WebSocket connection with the `graphql-transport-ws` subprotocol for each subscription, with `connection_init`, `connection_ack`, `next`, `complete`, `error`, ping and pong, cancel, and the exceptions of a rejected connection, a missing acknowledgement, a close code and a subprotocol mismatch. The declarative client is here too:
`GraphQLClientIntroductionAdvice` is the Micronaut introduction advice of an interface annotated with `@GraphQLClient`. It implements each method that carries
`@GraphQLOperation` from a plan that it builds on the first call (the compiled operation that the processor wrote, and the signature of the method), and leaves
any other method to the Micronaut HTTP client.

## Responsibility

- The public packages of the client: `io.micronaut.graphql.tools.client` (the root), `...client.annotation`, `...client.registry`,
  `...client.exceptions` and `...client.observer`. The root holds `GraphQLHttpClient`, `GraphQLWebSocketClient`, `GraphQLRequest`, `GraphQLResponse`, `GraphQLSession`, `GraphQLError`, `OperationDescriptor`, `OperationType`, `GraphQLMediaTypes` and
  `GraphQLClientAttributes`; the annotation package holds the three annotations; the registry package holds `GraphQLHttpClients`; the observer package holds `GraphQLClientObserver` and `GraphQLClientOutcome`, the observer of the calls of a client; the exceptions package holds `GraphQLClientException`,
  `GraphQLErrorsException`, `GraphQLTransportException` and the subscription exceptions (`GraphQLSubscriptionException`, `GraphQLConnectionRejectedException`, `GraphQLConnectionTimeoutException`, `GraphQLSubprotocolException`).
- The internal packages: `...client.internal` (the call path and its observer wiring), `...client.internal.serde` (the Micronaut Serialization codec: it
  encodes a request, decodes the response envelope with the presence of `data` and unwraps the single root field of `data`) and `...client.internal.ws` (the WebSocket transport).
- The `checkNoGraphQLJava` task, part of `check`: it fails when graphql-java or the graphql-tools runtime is on a main
  classpath of this module.

Not in this module: the server (`graphql-tools`) and the transport of the server (`micronaut-graphql`). The native tests of
the client are the `nativeSerdeTest` tasks of `test-suite-java` and `test-suite-kotlin` and the client smoke test of
`test-suite-groovy` (`nativeSmokeTest`).

## Packages

Each package has a `package-info.java`. See the [API map](../CONTRIBUTING.md#api-map).

| Package | Audience | Holds |
| --- | --- | --- |
| `io.micronaut.graphql.tools.client` | Public API | The low-level client, the request, response, error, operation descriptor, operation type, media types and request attributes, `InputValue`, the omitted, `null` or present state of a nullable variable or input field, `ScalarCodec`, the base of the generated codecs of custom scalars, and `OtherType`, the marker of the fallback member of an abstract selection that the generator writes |
| `...client.annotation` | Public API | `GraphQLClient`, `GraphQLOperation` and `GraphQLVariable` |
| `...client.registry` | Public API | `GraphQLHttpClients`, the registry of clients by service id or URL |
| `...client.exceptions` | Public API | The exceptions of a client call |
| `...client.observer` | Public API | `GraphQLClientObserver` and `GraphQLClientOutcome`, the observer of the calls of a client (experimental) |
| `...client.internal` | Internal | The call path (the implementation of `GraphQLHttpClient`, the response classifier, the optional trace propagation of the builder and the factory of the injection points), the introduction advice of the declarative client with its per-method `OperationPlan`, the startup check for Micronaut Serialization and `GraphQLOperationMetadata`, the annotation that the compile-time visitor writes on an operation method |
| `...client.internal.multipart` | Internal | The multipart request of an `Upload`: finds the files while the request is encoded and builds the body of the GraphQL multipart request specification |
| `...client.internal.serde` | Internal | The Serde codec of the request, with the array-backed request of a declarative call, and of the response envelope |
| `...client.internal.ws` | Internal | The WebSocket transport, present with the Micronaut WebSocket client |

## Version check

`GeneratorVersionGuard` (internal, an eager bean) compares the version that the generator stamped on generated code
(`META-INF/micronaut-graphql-tools/codegen.properties`) with the version of this module, which the build writes to
`META-INF/micronaut-graphql-tools/client.properties`. A patch difference is accepted; another difference is logged once or stops the
startup, as `micronaut.graphql.tools.client.version-check` (`OFF`, `WARN` by default, `FAIL`) says. `resource-config.json` includes both
files in a native image. Code without a stamp is not checked.

The same stamp has a `packages` line: the packages of the generated models, inputs, enums, scalar codecs and operation variables. A
client from `GraphQLHttpClient.builder()` that gets no `objectMapper(...)` reads the stamps that the context class loader of the
calling thread sees (`GeneratedPackages`, internal) and creates one mapper, limited to this module's package and the stamped packages,
that it owns and closes after its transport; `modelPackages(...)` lists the packages instead. The list matters for the Serde beans of the
generated code (the scalar codecs and custom serdes), not for a plain `@Serdeable` model. A module whose stamp is not on the class path
or lacks the line (a spec or execution with `publishTypeMappings = false`, a jar that kept only one stamp, an older generator) needs
`modelPackages(...)` or its own mapper.

## Who uses it

Applications that call a GraphQL server from Micronaut, and do not serve GraphQL themselves.

## Public and internal

- The public packages hold the API. Every class under `io.micronaut.graphql.tools.client.internal` is `@Internal`.
- The API names no graphql-java, graphql-tools, Jackson or Reactor type.

## Relation to other modules

- Depends on `micronaut-http-client-core` (`api`), on the Micronaut Serialization API (`api`, `micronaut-serde-api`) and on JSpecify (`api`, `org.jspecify:jspecify`, annotations only: the client models that the code generator writes use its nullable annotation, so they compile with this module and the JSON implementation of Micronaut Serialization alone).
- Depends on the Micronaut WebSocket client and the retry module at compile time only (`compileOnly`); an application adds them
  to use the subscriptions and the retries.
- Depends on the OpenTelemetry API (`io.opentelemetry:opentelemetry-api`) at compile time only (`compileOnly`), for the builder settings
  `propagateTraceContext` and `propagateBaggage`. Only `internal.TracePropagation` knows that the API is optional, and only
  `internal.OpenTelemetryInjector` uses it; with a setting on and the API missing, `build()` fails, and with both off no OpenTelemetry
  class is loaded. The specs of the settings are `ClientTracePropagationSpec` here and `BuilderClientPropagationSpec` in
  `graphql-tools-opentelemetry`, which runs a call end to end through a server span.
- It does not depend on `graphql-tools`, `graphql-tools-binding` or `graphql-tools-processor`. `checkNoGraphQLJava` keeps it so.
- It is published with the other library modules and managed by `graphql-tools-bom`.

## Build and test

Run from the repository root:

```
./gradlew :micronaut-graphql-tools-client:check
```

The module compiles with `--release 25`, so the check runs on JDK 25. The Spock specs run the codec on Micronaut Serialization, and `OperationDescriptorSpec` runs the operation descriptors: the decoders on their own, the execution of a query and a mutation against a stub library server, and a transport of the consumer that posts a document itself. `GraphQLHttpClientSpec` runs the client against a stub server on an embedded Netty server (the matrix of statuses by body kind, the POST and GET requests, the filters, the discovery by service id, the timeouts and the blocking call on an event loop). `ClientAnnotationsSpec` checks that the aliases of `@GraphQLClient` resolve to `@Client`. `DeclarativeClientSpec` runs declarative clients, with hand-written compiled operations, against an echo server: every return type, the variables and their encoding, headers and cookies, GET, errors, Micronaut Retry, a filter by service id and the refusals of an unsupported signature. The end-to-end run, with the compiled operations that the processor writes, is `DeclarativeLibraryClientTest` in `test-suite-serde`. `checkNoGraphQLJava` runs as
part of `check`.
