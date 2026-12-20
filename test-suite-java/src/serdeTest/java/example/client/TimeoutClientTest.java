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

import example.client.ServiceClient.Viewer;
import io.micronaut.graphql.tools.client.GraphQLClientAttributes;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TimeoutClientTest implements TestPropertyProvider {

    @Inject
    TimeoutClient client;

    @Inject
    @GraphQLClient(value = "/", endpoint = "/slow/graphql")
    GraphQLHttpClient lowLevel;

    @Inject
    SlowServer server;

    @Override
    public Map<String, String> getProperties() {
        return Map.of("micronaut.server.port", "-1", "example.client.viewer-timeout", "300ms");
    }

    @AfterEach
    void fastServer() {
        server.delay(Duration.ZERO);
    }

    @Test
    void aSlowCallFailsAtItsDeadline() {
        server.delay(Duration.ofSeconds(2));
        // tag::declarative[]
        GraphQLTransportException failure = assertThrows(GraphQLTransportException.class, () -> client.quick());

        assertTrue(failure.isTimeout());
        assertEquals("transport-timeout", failure.getCode());
        // end::declarative[]
        // the deadline can come from a property, and an operation without one waits for the transport
        assertTrue(assertThrows(GraphQLTransportException.class, () -> client.configurable()).isTimeout());
        assertEquals(new Viewer("bob"), client.unbounded());
    }

    @Test
    void aFastCallIsNotAffected() {
        client.unbounded();
        assertEquals(new Viewer("bob"), client.quick());
    }

    @Test
    void aRequestCarriesItsDeadline() {
        server.delay(Duration.ofSeconds(2));
        // tag::request[]
        GraphQLRequest<Map<String, Object>> request = GraphQLRequest.builder()
                .document("{ currentUser { username } }")
                .timeout(Duration.ofMillis(300))
                .build();

        GraphQLTransportException failure = assertThrows(GraphQLTransportException.class, () -> lowLevel.executeBlocking(request));

        assertTrue(failure.isTimeout());
        // end::request[]
    }

    @Test
    void anAttributeBoundsACallThatHasNoRequest() {
        server.delay(Duration.ofSeconds(2));
        GraphQLRequest<Map<String, Object>> request = GraphQLRequest.builder().document("{ currentUser { username } }").build();
        // tag::attribute[]
        GraphQLTransportException failure = assertThrows(GraphQLTransportException.class,
                () -> lowLevel.executeBlocking(request, http -> http.setAttribute(GraphQLClientAttributes.TIMEOUT, Duration.ofMillis(300))));

        assertTrue(failure.isTimeout());
        // end::attribute[]
        assertFalse(lowLevel.executeBlocking(request).hasErrors());
    }

}
