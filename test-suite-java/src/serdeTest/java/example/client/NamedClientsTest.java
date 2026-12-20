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

import io.micronaut.context.BeanProvider;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.registry.GraphQLHttpClients;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NamedClientsTest implements TestPropertyProvider {

    private static final GraphQLRequest<Map<String, Object>> SEARCH =
            GraphQLRequest.builder().document("{ searchProfile(contains: \"bob\") { username } }").build();

    private static final Map<String, Object> BOB = Map.of("searchProfile", List.of(Map.of("username", "bob")));

    // tag::named-injection[]
    @Inject
    @Named("shop-a")
    GraphQLHttpClient shopA;

    @Inject
    @Named("shop-b")
    GraphQLHttpClient shopB;

    @Inject
    @Named("shop-a")
    BeanProvider<GraphQLHttpClient> lazyShopA;
    // end::named-injection[]

    // tag::registry-injection[]
    @Inject
    GraphQLHttpClients clients;
    // end::registry-injection[]

    // tag::named-configuration[]
    @Override
    public Map<String, String> getProperties() {
        return Map.of(
                "micronaut.server.port", "-1",
                "micronaut.graphql.tools.client.clients.shop-a.service-id", "example",
                "micronaut.graphql.tools.client.clients.shop-a.endpoint", "/graphql",
                "micronaut.graphql.tools.client.clients.shop-b.service-id", "example",
                "micronaut.graphql.tools.client.clients.shop-b.endpoint", "/graphql",
                "micronaut.graphql.tools.client.clients.shop-b.fail-on-error-status", "true");
    }
    // end::named-configuration[]

    @Test
    void aNamedClientCallsItsServer() {
        // tag::named-call[]
        GraphQLResponse<Map<String, Object>> response = shopA.executeBlocking(SEARCH);

        assertEquals(BOB, response.dataOrThrow());
        // end::named-call[]
    }

    @Test
    void aProviderResolvesTheNamedClientWhenItIsAsked() {
        // tag::named-provider[]
        GraphQLHttpClient client = lazyShopA.get();

        assertSame(shopA, client);
        // end::named-provider[]
    }

    @Test
    void aClientThatFailsOnAnErrorStatusIsAnotherClient() {
        // tag::named-status[]
        assertNotSame(shopA, shopB);
        // end::named-status[]
        assertEquals(BOB, shopB.executeBlocking(SEARCH).dataOrThrow());
    }

    @Test
    void theRegistryReturnsTheClientOfAKey() {
        // tag::registry-call[]
        GraphQLHttpClient client = clients.forService("example");

        assertSame(client, clients.forService("example"));
        assertSame(shopA, client);
        assertEquals(BOB, client.executeBlocking(SEARCH).dataOrThrow());
        // end::registry-call[]
    }

    @Test
    void aClientOfATargetThatIsKnownAtRunTimeIsCreatedOnTheFirstCall() {
        // tag::registry-endpoint[]
        String tenant = "example"; // from a request, a database or the configuration

        GraphQLHttpClient client = clients.forService(tenant, "/graphql");

        assertEquals(BOB, client.executeBlocking(SEARCH).dataOrThrow());
        // end::registry-endpoint[]
    }

}
