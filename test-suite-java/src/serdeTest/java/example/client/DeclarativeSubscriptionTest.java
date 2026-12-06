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
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

// the JDK HTTP client has no WebSocket support
@DisabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk")
@MicronautTest
class DeclarativeSubscriptionTest {

    private static final Duration WAIT = Duration.ofSeconds(10);

    @Inject
    TicksClient client;

    @Test
    void aPublisherMethodStreamsTheRootFieldAndCompletesWithTheServer() {
        // tag::stream[]
        List<Integer> ticks = Flux.from(client.ticks(3)).collectList().block(WAIT);

        assertEquals(List.of(1, 2, 3), ticks);
        // end::stream[]
    }

    @Test
    void aStreamOfResponsesKeepsTheResponseOfEachResult() {
        List<GraphQLResponse<Integer>> responses = Flux.from(client.responses(2)).collectList().block(WAIT);

        assertEquals(List.of(1, 2), responses.stream().map(GraphQLResponse::data).toList());
    }

    @Test
    void eachSubscriptionOfTheStreamOpensAConnection() {
        Flux<Integer> stream = Flux.from(client.ticks(1));

        assertEquals(List.of(1), stream.collectList().block(WAIT));
        assertEquals(List.of(1), stream.collectList().block(WAIT));
    }
}
