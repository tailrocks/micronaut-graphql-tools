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
package example.floor;

import graphql.GraphQL;
import io.micronaut.context.ApplicationContext;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Runs on the JVM and as a native binary (nativeTest): the startup check of the graphql-java floor (#1796) at fail. On the JVM the
// graphql-java of the leg is at the floor or its jar holds no version (26.x); in a native image the version is unknown. Either way
// the check does not fail a healthy application.
class GraphQLJavaFloorTest {

    @Test
    void theStartupSucceedsWithTheFloorCheckAtFail() {
        try (ApplicationContext context = ApplicationContext.run(Map.of("micronaut.graphql.tools.checks.graphql-java-floor", "fail"))) {
            assertTrue(context.isRunning());
            assertNotNull(context.getBean(GraphQL.class));
        }
    }

}
