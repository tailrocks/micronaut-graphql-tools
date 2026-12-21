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
import io.micronaut.graphql.tools.client.testing.junit.GraphQLStubExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The annotation: the endpoint is /graphql, a new server for each test, and the server is a parameter of tests and lifecycle methods. */
@Tag("fixture")
@ExtendWith(GraphQLStubExtension.class)
class ExtendWithFixture {

    private GraphQLStubServer fromLifecycle;

    @BeforeEach
    void keepTheServer(GraphQLStubServer server) {
        fromLifecycle = server;
    }

    @Test
    void first(GraphQLStubServer server) throws Exception {
        assertEquals("/graphql", server.getEndpoint().getPath());
        assertEquals(fromLifecycle, server);
        FixtureSupport.exercise(ExtendWithFixture.class, server, "one");
    }

    @Test
    void second(GraphQLStubServer server) throws Exception {
        FixtureSupport.exercise(ExtendWithFixture.class, server, "two");
    }

    @Test
    void third(GraphQLStubServer server) throws Exception {
        FixtureSupport.exercise(ExtendWithFixture.class, server, "three");
    }
}
