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
package example.replaced;

import graphql.schema.GraphQLSchema;
import graphql.schema.StaticDataFetcher;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import io.micronaut.configuration.graphql.GraphQLController;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.internal.http.LibraryGraphQLController;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.annotation.QueryValue;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.web.router.Router;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code micronaut.graphql.tools.http.enabled=false}: the library registers no route at {@code graphql.path}, and an
 * application controller there serves it through the library's {@link GraphQLInvocation}.
 */
class HttpRouteSwitchTest {

    private static final String SPEC = "HttpRouteSwitchTest";

    private static final Map<String, Object> SWITCHED_OFF = Map.of(
            "spec.name", SPEC,
            "micronaut.server.port", -1,
            "micronaut.graphql.tools.http.enabled", false,
            "graphql.graphql-ws.enabled", true);

    @Test
    void anApplicationControllerServesTheRouteAndNoControllerOfTheLibraryExists() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, SWITCHED_OFF)) {
            ApplicationContext context = server.getApplicationContext();

            assertFalse(context.containsBean(LibraryGraphQLController.class));
            // Without the library's route-less stand-in, the controller of micronaut-graphql would come back at this path.
            assertEquals(List.of(ApplicationRoute.class.getName()), controllersAt(context, "/graphql"));
            assertEquals("application route: application schema", post(context, server, "{ owner }"));
        }
    }

    @Test
    void theLibraryServesTheRouteByDefault() {
        try (ApplicationContext context = ApplicationContext.run(Map.of("micronaut.server.port", -1))) {
            List<String> owners = controllersAt(context, "/graphql");

            assertTrue(owners.contains(LibraryGraphQLController.class.getName()), owners.toString());
            assertFalse(owners.contains(GraphQLController.class.getName()), owners.toString());
        }
    }

    @Test
    void theInvocationStillRefusesAMutationOverGet() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, SWITCHED_OFF);
             HttpClient client = server.getApplicationContext().createBean(HttpClient.class, server.getURL())) {
            HttpClientResponseException refused = assertThrows(HttpClientResponseException.class, () -> client.toBlocking()
                    .retrieve(HttpRequest.GET("/graphql?query=mutation%20%7B%20touch%20%7D"), String.class));

            assertEquals(HttpStatus.METHOD_NOT_ALLOWED, refused.getStatus(), refused.getResponse().getBody(String.class).orElse(""));
            assertEquals("POST", refused.getResponse().header("Allow"));
        }
    }

    @Test
    void theWebSocketLaneStillRuns() throws Exception {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, SWITCHED_OFF)) {
            BlockingQueue<String> frames = new LinkedBlockingQueue<>();
            java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
            WebSocket socket = client.newWebSocketBuilder()
                    .subprotocols("graphql-transport-ws")
                    .connectTimeout(Duration.ofSeconds(10))
                    .buildAsync(URI.create("ws://" + server.getHost() + ":" + server.getPort() + "/graphql-ws"), new Frames(frames))
                    .get(10, TimeUnit.SECONDS);
            try {
                socket.sendText("{\"type\":\"connection_init\"}", true).get(10, TimeUnit.SECONDS);
                assertTrue(next(frames).contains("\"connection_ack\""));
                socket.sendText("{\"id\":\"1\",\"type\":\"subscribe\",\"payload\":{\"query\":\"{ owner }\"}}", true)
                        .get(10, TimeUnit.SECONDS);
                String result = next(frames);
                assertTrue(result.contains("\"next\"") && result.contains("application schema"), result);
                assertTrue(next(frames).contains("\"complete\""));
            } finally {
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "done");
            }
        }
    }

    @Test
    void theInvocationIsTheLibrarys() {
        try (ApplicationContext context = ApplicationContext.run(SWITCHED_OFF)) {
            assertTrue(context.getBean(GraphQLInvocation.class).getClass().getName().contains("LibraryGraphQLInvocation"));
        }
    }

    private static List<String> controllersAt(ApplicationContext context, String path) {
        return context.getBean(Router.class).uriRoutes()
                .filter(route -> route.getUriMatchTemplate().toPathString().equals(path))
                .map(route -> route.getDeclaringType().getName())
                .distinct()
                .toList();
    }

    private static String next(BlockingQueue<String> frames) throws InterruptedException {
        String frame = frames.poll(10, TimeUnit.SECONDS);
        assertTrue(frame != null, "no frame within 10 seconds");
        return frame;
    }

    private static String post(ApplicationContext context, EmbeddedServer server, String query) {
        try (HttpClient client = context.createBean(HttpClient.class, server.getURL())) {
            return client.toBlocking().retrieve(
                    HttpRequest.POST("/graphql", query).contentType(MediaType.TEXT_PLAIN_TYPE), String.class);
        }
    }

    private static final class Frames implements WebSocket.Listener {

        private final BlockingQueue<String> frames;

        Frames(BlockingQueue<String> frames) {
            this.frames = frames;
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            frames.add(data.toString());
            webSocket.request(1);
            return null;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

    }

    /** The application's own route at {@code graphql.path}: it runs the query it is given through the library's invocation. */
    @Controller("/graphql")
    @Requires(property = "spec.name", value = SPEC)
    static class ApplicationRoute {

        private final GraphQLInvocation invocation;

        ApplicationRoute(GraphQLInvocation invocation) {
            this.invocation = invocation;
        }

        @Post(consumes = MediaType.TEXT_PLAIN, produces = MediaType.TEXT_PLAIN)
        Publisher<String> post(@Body String query, HttpRequest<?> request) {
            return run(query, request);
        }

        @Get(produces = MediaType.TEXT_PLAIN)
        Publisher<String> get(@QueryValue String query, HttpRequest<?> request) {
            return run(query, request);
        }

        private Publisher<String> run(String query, HttpRequest<?> request) {
            return Mono.from(invocation.invoke(new GraphQLInvocationData(query, null, Collections.emptyMap()), request,
                            HttpResponse.<String>ok()))
                    .map(result -> "application route: " + ((Map<?, ?>) result.getData()).values().iterator().next());
        }

    }

    @Factory
    @Requires(property = "spec.name", value = SPEC)
    static class Schema {

        @Bean
        @Singleton
        GraphQLSchema schema() {
            return new SchemaGenerator().makeExecutableSchema(
                    new SchemaParser().parse("schema { query: Query mutation: Mutation } type Query { owner: String } type Mutation { touch: String }"),
                    RuntimeWiring.newRuntimeWiring()
                            .type("Query", type -> type.dataFetcher("owner", new StaticDataFetcher("application schema")))
                            .type("Mutation", type -> type.dataFetcher("touch", new StaticDataFetcher("touched")))
                            .build());
        }

    }

}
