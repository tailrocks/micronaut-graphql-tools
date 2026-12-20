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
package example.client

import io.micronaut.context.BeanProvider
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.registry.GraphQLHttpClients
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import io.micronaut.test.support.TestPropertyProvider
import jakarta.inject.Inject
import jakarta.inject.Named
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NamedClientsTest : TestPropertyProvider {

    // tag::named-injection[]
    @Inject
    @Named("shop-a")
    lateinit var shopA: GraphQLHttpClient

    @Inject
    @Named("shop-b")
    lateinit var shopB: GraphQLHttpClient

    @Inject
    @Named("shop-a")
    lateinit var lazyShopA: BeanProvider<GraphQLHttpClient>
    // end::named-injection[]

    // tag::registry-injection[]
    @Inject
    lateinit var clients: GraphQLHttpClients
    // end::registry-injection[]

    // tag::named-configuration[]
    override fun getProperties(): Map<String, String> {
        return mapOf(
            "micronaut.server.port" to "-1",
            "micronaut.graphql.tools.client.clients.shop-a.service-id" to "example",
            "micronaut.graphql.tools.client.clients.shop-a.endpoint" to "/graphql",
            "micronaut.graphql.tools.client.clients.shop-b.service-id" to "example",
            "micronaut.graphql.tools.client.clients.shop-b.endpoint" to "/graphql",
            "micronaut.graphql.tools.client.clients.shop-b.fail-on-error-status" to "true"
        )
    }
    // end::named-configuration[]

    private val search = GraphQLRequest.builder().document("{ searchProfile(contains: \"bob\") { username } }").build()

    private val bob = mapOf("searchProfile" to listOf(mapOf("username" to "bob")))

    @Test
    fun aNamedClientCallsItsServer() {
        // tag::named-call[]
        val response = shopA.executeBlocking(search)

        assertEquals(bob, response.dataOrThrow())
        // end::named-call[]
    }

    @Test
    fun aProviderResolvesTheNamedClientWhenItIsAsked() {
        // tag::named-provider[]
        val client = lazyShopA.get()

        assertSame(shopA, client)
        // end::named-provider[]
    }

    @Test
    fun aClientThatFailsOnAnErrorStatusIsAnotherClient() {
        // tag::named-status[]
        assertNotSame(shopA, shopB)
        // end::named-status[]
        assertEquals(bob, shopB.executeBlocking(search).dataOrThrow())
    }

    @Test
    fun theRegistryReturnsTheClientOfAKey() {
        // tag::registry-call[]
        val client = clients.forService("example")

        assertSame(client, clients.forService("example"))
        assertSame(shopA, client)
        assertEquals(bob, client.executeBlocking(search).dataOrThrow())
        // end::registry-call[]
    }

    @Test
    fun aClientOfATargetThatIsKnownAtRunTimeIsCreatedOnTheFirstCall() {
        // tag::registry-endpoint[]
        val tenant = "example" // from a request, a database or the configuration

        val client = clients.forService(tenant, "/graphql")

        assertEquals(bob, client.executeBlocking(search).dataOrThrow())
        // end::registry-endpoint[]
    }

}
