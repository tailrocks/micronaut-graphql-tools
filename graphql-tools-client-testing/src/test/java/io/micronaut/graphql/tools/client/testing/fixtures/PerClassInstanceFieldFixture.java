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
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An instance field under the per-class lifecycle: JUnit calls the class callbacks of the field, so the class shares one server,
 * reset after each test, like a {@code static} field.
 */
@Tag("fixture")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PerClassInstanceFieldFixture {

    @RegisterExtension
    final GraphQLStubExtension stub = FixtureSupport.track(PerClassInstanceFieldFixture.class, GraphQLStubExtension.forEndpoint("/graphql"));

    @Test
    void first() throws Exception {
        FixtureSupport.exercise(PerClassInstanceFieldFixture.class, stub.getServer(), "one");
    }

    @Test
    void second(GraphQLStubServer server) throws Exception {
        FixtureSupport.exercise(PerClassInstanceFieldFixture.class, server, "two");
    }

    @Test
    void third() throws Exception {
        FixtureSupport.exercise(PerClassInstanceFieldFixture.class, stub.getServer(), "three");
    }
}
