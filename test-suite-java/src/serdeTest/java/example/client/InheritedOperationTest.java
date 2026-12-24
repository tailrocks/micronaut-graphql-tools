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

import io.micronaut.context.BeanContext;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.function.Executable;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A client that extends another client does not get its operations, whichever of the two is called first. Each test starts its
 * own application, so that no client was called before.
 */
@MicronautTest(rebuildContext = true)
class InheritedOperationTest {

    private static final Duration WAIT = Duration.ofSeconds(10);

    @GraphQLClient(value = "/", schema = "server")
    public interface Base {
        @GraphQLOperation("query EchoLong($value: Long!) { echoLong(value: $value) }")
        Long blocking(Long value);

        @GraphQLOperation("query EchoLong($value: Long!) { echoLong(value: $value) }")
        CompletableFuture<Long> future(Long value);

        @GraphQLOperation("query EchoLong($value: Long!) { echoLong(value: $value) }")
        Publisher<Long> reactive(Long value);
    }

    @GraphQLClient(value = "/", endpoint = "/not-the-base", schema = "server")
    public interface Child extends Base {
    }

    @GraphQLClient(id = "/", webSocketEndpoint = "/open-subscriptions", schema = "ticks")
    public interface BaseTicks {
        @GraphQLOperation("subscription Ticks($count: Int) { ticks(count: $count) }")
        Publisher<Integer> ticks(int count);
    }

    @GraphQLClient(id = "/", webSocketEndpoint = "/not-the-base", schema = "ticks")
    public interface ChildTicks extends BaseTicks {
    }

    @Inject
    BeanContext context;

    Base base;

    @Inject
    Child child;

    BaseTicks baseTicks;

    @Inject
    ChildTicks childTicks;

    // a child is a bean of the parent type too, so the parent is picked from the beans of that type
    @BeforeEach
    void pickTheParents() {
        base = context.getBeansOfType(Base.class).stream().filter(bean -> !(bean instanceof Child)).findFirst().orElseThrow();
        baseTicks = context.getBeansOfType(BaseTicks.class).stream().filter(bean -> !(bean instanceof ChildTicks)).findFirst().orElseThrow();
    }

    @Test
    void theChildHasNoOperationAfterTheParentWasCalled() {
        theParentAnswers();

        theChildFails();
    }

    @Test
    void theChildHasNoOperationBeforeTheParentWasCalled() {
        theChildFails();

        theParentAnswers();
    }

    @Test
    @DisabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk") // the JDK HTTP client has no WebSocket support
    void theChildHasNoSubscriptionAfterTheParentWasCalled() {
        assertEquals(List.of(1), Flux.from(baseTicks.ticks(1)).collectList().block(WAIT));

        assertMissing(() -> childTicks.ticks(1));
    }

    @Test
    @DisabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk") // the JDK HTTP client has no WebSocket support
    void theChildHasNoSubscriptionBeforeTheParentWasCalled() {
        assertMissing(() -> childTicks.ticks(1));

        assertEquals(List.of(1), Flux.from(baseTicks.ticks(1)).collectList().block(WAIT));
    }

    private void theParentAnswers() {
        assertEquals(1L, base.blocking(1L));
        assertEquals(2L, base.future(2L).join());
        assertEquals(3L, Flux.from(base.reactive(3L)).blockFirst(WAIT));
    }

    private void theChildFails() {
        assertMissing(() -> child.blocking(1L));
        assertMissing(() -> child.future(2L));
        assertMissing(() -> child.reactive(3L));
    }

    private static void assertMissing(Executable call) {
        GraphQLClientException failure = assertThrows(GraphQLClientException.class, call);
        assertEquals(GraphQLClientException.MISSING_OPERATION, failure.getCode());
        assertTrue(failure.getMessage().contains("declare it on the client interface itself"), failure.getMessage());
    }
}
