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
package io.micronaut.graphql.tools.client.testing.fixtures;

import io.micronaut.graphql.tools.client.testing.GraphQLStubServer;
import io.micronaut.graphql.tools.client.testing.Reply;
import io.micronaut.graphql.tools.client.testing.junit.GraphQLStubExtension;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What every fixture test does with its server, and where it leaves the server for the extension spec to inspect. */
final class FixtureSupport {

    /** The servers that each fixture class saw, by class name. */
    static final Map<String, List<GraphQLStubServer>> SERVERS = new ConcurrentHashMap<>();

    /** The extension that each fixture class registered through {@link #track}, by class name. */
    static final Map<String, GraphQLStubExtension> EXTENSIONS = new ConcurrentHashMap<>();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private FixtureSupport() {
    }

    // keeps the extension of a fixture, so that the spec can ask it for its server after the run
    static GraphQLStubExtension track(Class<?> fixture, GraphQLStubExtension extension) {
        EXTENSIONS.put(fixture.getName(), extension);
        return extension;
    }

    // sends one request to the endpoint of the server
    static HttpResponse<String> post(GraphQLStubServer server) throws IOException, InterruptedException {
        return HTTP.send(HttpRequest.newBuilder(server.getEndpoint())
                .POST(HttpRequest.BodyPublishers.ofString("{\"operationName\":\"Fixture\"}")).build(), HttpResponse.BodyHandlers.ofString());
    }

    // records the server, checks that it starts clean, stubs a reply, sends one request and checks the round trip
    static void exercise(Class<?> fixture, GraphQLStubServer server, String marker) throws IOException, InterruptedException {
        SERVERS.computeIfAbsent(fixture.getName(), name -> new CopyOnWriteArrayList<>()).add(server);
        assertTrue(server.getRequests().isEmpty(), "the server starts a test without requests");
        server.replyWith(Reply.data("{\"marker\":\"" + marker + "\"}"));
        HttpResponse<String> response = post(server);
        assertEquals(200, response.statusCode());
        assertEquals("{\"data\":{\"marker\":\"" + marker + "\"}}", response.body());
        assertEquals("Fixture", server.getOnlyRequest().operationName());
    }
}
