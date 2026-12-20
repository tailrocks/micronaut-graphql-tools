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
package example.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.serde.ObjectMapper;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Scope;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TracePropagationTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String SPAN_ID = "00f067aa0ba902b7";

    @Test
    void aBuilderClientJoinsTheTraceOfItsCallerWhenItIsAskedTo() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/graphql", exchange -> answer(exchange, received));
        server.start();
        try (ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), "io.micronaut.graphql.tools.client")) {
            URI endpoint = URI.create("http://localhost:" + server.getAddress().getPort() + "/graphql");

            // tag::trace-propagation[]
            GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                    .endpoint(endpoint)
                    .objectMapper(mapper)
                    // traceparent, and tracestate when the current span has one
                    .propagateTraceContext(true)
                    // the baggage of the caller, which is a separate decision: send it only to a server that may see all of it
                    .propagateBaggage(true)
                    .build();
            // end::trace-propagation[]

            try {
                GraphQLRequest<Map<String, Object>> request = GraphQLRequest.builder().document("query Lookup { a }").build();
                SpanContext caller = SpanContext.create(TRACE_ID, SPAN_ID, TraceFlags.getSampled(), TraceState.getDefault());
                try (Scope span = Span.wrap(caller).makeCurrent();
                     Scope baggage = Baggage.builder().put("tenant", "books").build().makeCurrent()) {
                    client.executeBlocking(request);
                }
                // no current span and no baggage: the client starts no trace of its own
                client.executeBlocking(request);

                assertEquals(List.of("traceparent=00-" + TRACE_ID + "-" + SPAN_ID + "-01 baggage=tenant=books",
                        "traceparent=null baggage=null"), received);
            } finally {
                client.close();
            }
        } finally {
            server.stop(0);
        }
    }

    private static void answer(HttpExchange exchange, List<String> received) throws IOException {
        try {
            exchange.getRequestBody().readAllBytes();
            received.add("traceparent=" + exchange.getRequestHeaders().getFirst("traceparent")
                    + " baggage=" + exchange.getRequestHeaders().getFirst("baggage"));
            byte[] bytes = "{\"data\":{\"a\":1}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        } finally {
            exchange.close();
        }
    }
}
