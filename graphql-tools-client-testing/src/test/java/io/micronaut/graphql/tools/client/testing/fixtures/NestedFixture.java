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
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** A nested class shares the server of the class that registers the extension: the server starts and closes once. */
@Tag("fixture")
class NestedFixture {

    @RegisterExtension
    static final GraphQLStubExtension STUB = FixtureSupport.track(NestedFixture.class, GraphQLStubExtension.forEndpoint("/graphql"));

    @Test
    void outer(GraphQLStubServer server) throws Exception {
        FixtureSupport.exercise(NestedFixture.class, server, "outer");
    }

    @Nested
    class Inner {

        @Test
        void inner(GraphQLStubServer server) throws Exception {
            FixtureSupport.exercise(NestedFixture.class, server, "inner");
        }
    }
}
