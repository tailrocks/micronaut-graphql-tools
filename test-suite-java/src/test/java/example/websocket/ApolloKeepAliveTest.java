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
package example.websocket;

import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsKeepAlive;
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsKeepAlive;
import io.micronaut.context.ApplicationContext;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@MicronautTest(startApplication = false)
class ApolloKeepAliveTest {

    @Inject
    ApplicationContext applicationContext;

    @Test
    @SuppressWarnings("deprecation")
    void theKeepAliveSenderOfTheApolloProtocolIsNotABeanWhileTheApolloSupportIsOff() {
        assertTrue(applicationContext.getBeanDefinitions(GraphQLApolloWsKeepAlive.class).isEmpty());
        assertTrue(applicationContext.getBeanDefinitions(LibraryGraphQLApolloWsKeepAlive.class).isEmpty());
    }

    @Test
    @SuppressWarnings("deprecation")
    void theApolloSupportKeepsItsKeepAliveSender() {
        try (ApplicationContext context = ApplicationContext.builder(Map.<String, Object>of(
                "graphql.graphql-apollo-ws.enabled", true, "micronaut.graphql.tools.eager-init", false)).start()) {
            assertFalse(context.getBeanDefinitions(LibraryGraphQLApolloWsKeepAlive.class).isEmpty());
        }
    }

}
