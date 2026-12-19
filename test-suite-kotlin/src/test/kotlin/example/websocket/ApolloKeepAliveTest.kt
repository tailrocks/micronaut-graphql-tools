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
package example.websocket

import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsKeepAlive
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsKeepAlive
import io.micronaut.context.ApplicationContext
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ApolloKeepAliveTest {

    @Test
    @Suppress("DEPRECATION")
    fun theKeepAliveSenderOfTheApolloProtocolIsNotABeanWhileTheApolloSupportIsOff() {
        ApplicationContext.builder(mapOf("micronaut.graphql.tools.eager-init" to false)).start().use { context ->
            assertTrue(context.getBeanDefinitions(GraphQLApolloWsKeepAlive::class.java).isEmpty())
            assertTrue(context.getBeanDefinitions(LibraryGraphQLApolloWsKeepAlive::class.java).isEmpty())
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun theApolloSupportKeepsItsKeepAliveSender() {
        ApplicationContext.builder(
            mapOf("graphql.graphql-apollo-ws.enabled" to true, "micronaut.graphql.tools.eager-init" to false)
        ).start().use { context ->
            assertFalse(context.getBeanDefinitions(LibraryGraphQLApolloWsKeepAlive::class.java).isEmpty())
        }
    }

}
