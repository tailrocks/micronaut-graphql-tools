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

import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@MicronautTest
class DeclarativeSubscriptionTest {

    private static final Duration WAIT = Duration.ofSeconds(10);

    @Inject
    TicksClient client;

    @Test
    @DisabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk") // the JDK HTTP client has no WebSocket support
    void aPublisherMethodStreamsTheRootFieldAndCompletesWithTheServer() {
        // tag::stream[]
        List<Integer> ticks = Flux.from(client.ticks(3)).collectList().block(WAIT);

        assertEquals(List.of(1, 2, 3), ticks);
        // end::stream[]
    }

    @Test
    @DisabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk") // the JDK HTTP client has no WebSocket support
    void aStreamOfResponsesKeepsTheResponseOfEachResult() {
        List<GraphQLResponse<Integer>> responses = Flux.from(client.responses(2)).collectList().block(WAIT);

        assertEquals(List.of(1, 2), responses.stream().map(GraphQLResponse::data).toList());
    }

    @Test
    @DisabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk") // the JDK HTTP client has no WebSocket support
    void eachSubscriptionOfTheStreamOpensAConnection() {
        Flux<Integer> stream = Flux.from(client.ticks(1));

        assertEquals(List.of(1), stream.collectList().block(WAIT));
        assertEquals(List.of(1), stream.collectList().block(WAIT));
    }

    @Test
    @EnabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk")
    void withoutAWebSocketTransportASubscriptionMethodFailsClearly() {
        GraphQLClientException failure = assertThrows(GraphQLClientException.class, () -> client.ticks(1));

        assertTrue(failure.getMessage().contains("needs the Micronaut WebSocket client"), failure.getMessage());
    }
}
