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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The same under the per-class lifecycle, with an instance field and a non-static {@code @BeforeAll} method. */
@Tag("fixture")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PerClassBeforeAllRuleFixture {

    @RegisterExtension
    final GraphQLStubExtension stub = FixtureSupport.track(PerClassBeforeAllRuleFixture.class, GraphQLStubExtension.forEndpoint("/graphql"));

    @BeforeAll
    void seed(GraphQLStubServer server) {
        server.replyWith(Reply.data("{\"seeded\":true}"));
    }

    @Test
    @Order(1)
    void theFirstTestSeesTheRule(GraphQLStubServer server) throws Exception {
        var response = FixtureSupport.post(server);
        assertEquals(200, response.statusCode());
        assertEquals("{\"data\":{\"seeded\":true}}", response.body());
    }

    @Test
    @Order(2)
    void theSecondTestDoesNot(GraphQLStubServer server) throws Exception {
        var response = FixtureSupport.post(server);
        assertEquals(500, response.statusCode());
        assertTrue(response.body().startsWith("no stub matched"), response.body());
    }
}
