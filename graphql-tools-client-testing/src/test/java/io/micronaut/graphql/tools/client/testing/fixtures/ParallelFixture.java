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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

/** Four tests that wait for each other, so that their four servers are alive together: no test sees the traffic of another. */
@Tag("fixture")
@ExtendWith(GraphQLStubExtension.class)
@Execution(ExecutionMode.CONCURRENT)
class ParallelFixture {

    private static final CyclicBarrier ALL_STARTED = new CyclicBarrier(4);

    @Test
    void a(GraphQLStubServer server) throws Exception {
        together(server, "a");
    }

    @Test
    void b(GraphQLStubServer server) throws Exception {
        together(server, "b");
    }

    @Test
    void c(GraphQLStubServer server) throws Exception {
        together(server, "c");
    }

    @Test
    void d(GraphQLStubServer server) throws Exception {
        together(server, "d");
    }

    private static void together(GraphQLStubServer server, String marker) throws Exception {
        ALL_STARTED.await(20, TimeUnit.SECONDS);
        FixtureSupport.exercise(ParallelFixture.class, server, marker);
    }
}
