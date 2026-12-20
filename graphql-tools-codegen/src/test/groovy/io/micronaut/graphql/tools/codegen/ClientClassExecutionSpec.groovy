/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.tools.codegen

import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The generated client class runs against a GraphQL server that serves one schema for two tenants at two endpoints: each instance is
 * bound to a client that GraphQLHttpClient.builder() creates at run time, and its calls are the calls of the generated request classes.
 */
class ClientClassExecutionSpec extends Specification {

    @TempDir @Shared Path sharedDir

    static final Path FIXTURE = Paths.get(ClientClassExecutionSpec.getResource('/schema/client-class').toURI())

    static final String STUB = '''
        package com.example;

        import graphql.ExecutionInput;
        import graphql.ExecutionResult;
        import graphql.GraphQL;
        import graphql.schema.idl.RuntimeWiring;
        import graphql.schema.idl.SchemaGenerator;
        import graphql.schema.idl.SchemaParser;
        import io.micronaut.http.annotation.Body;
        import io.micronaut.http.annotation.Controller;
        import io.micronaut.http.annotation.PathVariable;
        import io.micronaut.http.annotation.Post;
        import io.micronaut.serde.ObjectMapper;
        import java.util.ArrayList;
        import java.util.LinkedHashMap;
        import java.util.List;
        import java.util.Map;
        import java.util.concurrent.CopyOnWriteArrayList;

        @Controller("/{tenant}/graphql")
        public class Stub {
            public static final List<String> BODIES = new CopyOnWriteArrayList<>();
            private static final String SDL = """
        @@SDL@@
        """;
            private final ObjectMapper mapper;
            private final Map<String, GraphQL> tenants = new LinkedHashMap<>();

            public Stub(ObjectMapper mapper) {
                this.mapper = mapper;
                for (String tenant : List.of("shop-a", "shop-b")) {
                    RuntimeWiring wiring = RuntimeWiring.newRuntimeWiring()
                            .type("Query", type -> type
                                    .dataFetcher("shop", env -> tenant)
                                    .dataFetcher("product", env -> {
                                        String id = env.getArgument("id");
                                        if ("none".equals(id)) {
                                            return null;
                                        }
                                        if ("boom".equals(id)) {
                                            throw new IllegalStateException("boom");
                                        }
                                        return Map.of("id", id, "name", "Product " + id + " of " + tenant);
                                    })
                                    .dataFetcher("productCount", env -> "shop-a".equals(tenant) ? 2 : 3)
                                    .dataFetcher("products", env -> {
                                        Integer first = env.getArgument("first");
                                        List<Map<String, String>> products = new ArrayList<>();
                                        for (int i = 1; i <= (first == null ? 2 : first); i++) {
                                            products.add(Map.of("id", String.valueOf(i), "name", "Product " + i + " of " + tenant));
                                        }
                                        return products;
                                    }))
                            .type("Mutation", type -> type
                                    .dataFetcher("renameProduct", env -> Map.of("id", env.<String>getArgument("id"),
                                            "name", env.<String>getArgument("name") + " in " + tenant)))
                            .build();
                    tenants.put(tenant, GraphQL.newGraphQL(new SchemaGenerator().makeExecutableSchema(new SchemaParser().parse(SDL), wiring)).build());
                }
            }

            @Post(produces = "application/json")
            public String post(@PathVariable String tenant, @Body String body) throws Exception {
                BODIES.add(tenant + " " + body);
                Map<?, ?> request = mapper.readValue(body, Map.class);
                Map<String, Object> variables = new LinkedHashMap<>();
                if (request.get("variables") instanceof Map<?, ?> given) {
                    given.forEach((key, value) -> variables.put((String) key, value));
                }
                ExecutionResult result = tenants.get(tenant).execute(
                        ExecutionInput.newExecutionInput().query((String) request.get("query")).variables(variables).build());
                return mapper.writeValueAsString(result.toSpecification());
            }
        }
    '''

    @Shared def context
    @Shared def loader
    @Shared ClassLoader previous
    @Shared def shopA
    @Shared def shopB
    @Shared def clientA
    @Shared def clients = []

    def setupSpec() {
        def options = Options.builder().mode(Mode.CLIENT).packageName('com.example').generateClientClass(true).clientClass('ShopApi').build()
        def generated = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options)
                .withSchemaDirectory(FIXTURE).build().generate()
        assert generated.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        assert generated.files().every { !it.path().endsWith('Client.java') }
        def sdl = Files.readString(FIXTURE.resolve('schema.graphqls'))
        def compiled = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'client-class-run'), generated.files(),
                ['com/example/Stub.java': STUB.replace('@@SDL@@', sdl)], FIXTURE)
        assert compiled.success: compiled.toString()
        loader = compiled.isolated('codegen.client.server.classpath')
        previous = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = loader
        def application = loader.loadClass('io.micronaut.context.ApplicationContext')
        def server = application.run(loader.loadClass('io.micronaut.runtime.server.EmbeddedServer'), ['micronaut.server.port': -1])
        context = server.applicationContext
        // two clients that are made at run time, one for each endpoint of the same schema, as an application with one client for each tenant does
        shopA = bind(server, 'shop-a')
        shopB = bind(server, 'shop-b')
        clientA = clients[0]
    }

    def cleanupSpec() {
        clients*.close()
        context?.close()
        Thread.currentThread().contextClassLoader = previous
    }

    def "one class serves two endpoints of one schema, each instance with the client that it was given"() {
        expect:
        shopA.shopName() == 'shop-a'
        shopB.shopName() == 'shop-b'
        shopA.productCount() == 2
        shopB.productCount() == 3
        shopA.findProduct('7').name() == 'Product 7 of shop-a'
        shopB.findProduct('7').name() == 'Product 7 of shop-b'
    }

    def "the methods return the typed payload, a null for a null field, and take a mutation and an optional variable"() {
        expect:
        shopA.findProduct('none') == null
        shopA.renameProduct('1', 'Soap').name() == 'Soap in shop-a'
        shopB.renameProduct('1', 'Soap').name() == 'Soap in shop-b'
        shopA.listProducts(inputValue('omitted')).size() == 2
        shopA.listProducts(inputValue('of', 1)).size() == 1
        shopA.listProducts(inputValue('of', 3))*.id() == ['1', '2', '3']
    }

    def "a call through the class is the call of the generated request class on the same client"() {
        given:
        def request = newRequest('FindProduct', variables('FindProduct', '5'))

        expect:
        shopA.findProduct('5') == clientA.executeBlocking(request).dataOrThrow()
    }

    def "the request that the class sends is the document, the name and the variables of the request class, to the endpoint of its client"() {
        given:
        def bodies = loader.loadClass('com.example.Stub').BODIES
        bodies.clear()

        when:
        shopB.findProduct('9')
        def sent = bodies.last()
        def request = context.getBean(loader.loadClass('io.micronaut.serde.ObjectMapper')).readValue(sent.substring('shop-b '.length()), Map)

        then:
        sent.startsWith('shop-b ')
        request.operationName == 'FindProduct'
        request.query == loader.loadClass('com.example.model.FindProduct').DOCUMENT
        request.variables == [id: '9']
    }

    def "the future methods complete with the same payload"() {
        expect:
        shopA.findProductAsync('3').get(10, TimeUnit.SECONDS).name() == 'Product 3 of shop-a'
        shopB.productCountAsync().get(10, TimeUnit.SECONDS) == 3
        shopA.findProductAsync('none').get(10, TimeUnit.SECONDS) == null
        shopA.renameProductAsync('1', 'Soap').get(10, TimeUnit.SECONDS).name() == 'Soap in shop-a'
    }

    def "an error of the server is the exception of the client, from the blocking and from the future method"() {
        given:
        def errors = loader.loadClass('io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException')

        when:
        shopA.findProduct('boom')

        then:
        def blocking = thrown(Exception)
        errors.isInstance(blocking)
        blocking.message.contains('boom')

        when:
        shopA.findProductAsync('boom').get(10, TimeUnit.SECONDS)

        then:
        def failed = thrown(ExecutionException)
        errors.isInstance(failed.cause)
    }

    def "a failed future reaches exceptionally, handle and whenComplete as the GraphQLErrorsException itself, as on the interface"() {
        given:
        def errors = loader.loadClass('io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException')
        def completed = new CompletableFuture<Throwable>()

        when:
        def viaExceptionally = shopA.findProductAsync('boom').exceptionally { failure -> failure }.get(10, TimeUnit.SECONDS)
        def viaHandle = shopA.findProductAsync('boom').handle { value, failure -> failure }.get(10, TimeUnit.SECONDS)
        shopA.findProductAsync('boom').whenComplete { value, failure -> completed.complete(failure) }
        def viaWhenComplete = completed.get(10, TimeUnit.SECONDS)

        then:
        [viaExceptionally, viaHandle, viaWhenComplete].every { errors.isInstance(it) }
    }

    def "a failure of the source passes through unwrapped: a wrapped cause is unwrapped, a plain exception is kept"() {
        given:
        def source = new CompletableFuture()
        def operations = operationsOver(source)

        when:
        source.completeExceptionally(failure)
        def seen = operations.productCountAsync().exceptionally { it }.get(10, TimeUnit.SECONDS)

        then:
        seen.is(raw)

        where:
        raw                                | failure
        new IllegalStateException('plain') | raw
        new IllegalStateException('cause') | new CompletionException(raw)
    }

    def "cancelling the returned future cancels the source, so the exchange stops, as on the interface"() {
        given:
        def source = new CompletableFuture()
        def result = operationsOver(source).productCountAsync()

        when:
        result.cancel(true)

        then:
        result.cancelled
        source.cancelled
    }

    def "orTimeout on the returned future cancels the source and fails the result with the timeout"() {
        given:
        def source = new CompletableFuture()
        def sourceDone = new CountDownLatch(1)
        source.whenComplete { value, failure -> sourceDone.countDown() }
        def result = operationsOver(source).productCountAsync().orTimeout(50, TimeUnit.MILLISECONDS)

        when:
        result.get(10, TimeUnit.SECONDS)

        then:
        def failed = thrown(ExecutionException)
        failed.cause instanceof TimeoutException
        // the timeout completes the result and then runs its listeners, so the cancellation of the source can follow the return of get
        sourceDone.await(10, TimeUnit.SECONDS)
        source.cancelled
    }

    def "a completed source completes the result with its payload and the source is left alone"() {
        given:
        def source = new CompletableFuture()
        def operations = operationsOver(source)
        def count = operations.productCountAsync()

        when:
        source.complete(response(2))

        then:
        count.get(10, TimeUnit.SECONDS) == 2
        count.cancel(true) == false
        !source.cancelled
    }

    private def operationsOver(CompletableFuture source) {
        def type = loader.loadClass('io.micronaut.graphql.tools.client.GraphQLHttpClient')
        def client = Proxy.newProxyInstance(loader, [type] as Class[]) { proxy, method, args ->
            if (method.name == 'executeAsync' && args.length == 1) {
                return source
            }
            throw new UnsupportedOperationException(method.name)
        }
        loader.loadClass('com.example.ShopApi').getConstructors()[0].newInstance(client)
    }

    private Object response(Object data) {
        loader.loadClass('io.micronaut.graphql.tools.client.GraphQLResponse').getConstructors()[0].newInstance(data, true, [], [:], null)
    }

    private def bind(def server, String tenant) {
        def builder = loader.loadClass('io.micronaut.graphql.tools.client.GraphQLHttpClient').builder()
        def client = builder.endpoint(URI.create("http://localhost:${server.port}/${tenant}/graphql"))
                .objectMapper(context.getBean(loader.loadClass('io.micronaut.serde.ObjectMapper'))).build()
        clients << client
        def operations = loader.loadClass('com.example.ShopApi').getConstructors()[0].newInstance(client)
        operations
    }

    private Object newRequest(String name, Object variables) {
        loader.loadClass("com.example.model.${name}").getConstructors().find { it.parameterCount == 1 }.newInstance(variables)
    }

    private Object variables(String name, Object... values) {
        loader.loadClass("com.example.model.${name}Variables").getConstructors()[0].newInstance(values)
    }

    private Object inputValue(String factory, Object... arguments) {
        loader.loadClass('io.micronaut.graphql.tools.client.InputValue')."$factory"(*arguments)
    }
}
