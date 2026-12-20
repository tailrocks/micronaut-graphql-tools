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
package example.persistedqueries

import io.micronaut.context.ApplicationContext
import io.micronaut.http.HttpRequest
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.http.uri.UriBuilder
import io.micronaut.runtime.server.EmbeddedServer
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Runs on the JVM and as a native binary (nativeTest): automatic persisted queries over POST and over GET with a hash and no
// query, and an allow-list from a file and from a store bean of the application (#1839).
class PersistedQueriesTest {

    private val query = "{ persistedHello }"
    private val hash = "29be089d0cfd58a9272f0238f0291483cf579fb0271a535a173fdf64787e9f41"
    private val extensions = "{\"persistedQuery\":{\"version\":1,\"sha256Hash\":\"$hash\"}}"

    private fun start(mode: String, location: String?, vararg environments: String): EmbeddedServer {
        val properties = mutableMapOf<String, Any>(
            "micronaut.server.port" to -1,
            "micronaut.graphql.tools.persisted-queries.mode" to mode
        )
        if (location != null) {
            properties["micronaut.graphql.tools.persisted-queries.location"] = location
        }
        return ApplicationContext.run(EmbeddedServer::class.java, properties, *environments)
    }

    private fun post(client: HttpClient, body: String): String =
        client.toBlocking().retrieve(HttpRequest.POST("/graphql", body).contentType(MediaType.APPLICATION_JSON), String::class.java)

    @Test
    fun `a client registers a query once and then sends its hash only`() {
        start("apq", null, PERSISTED_QUERIES_ENVIRONMENT).use { server ->
            server.applicationContext.createBean(HttpClient::class.java, server.url).use { client ->
                val unknown = post(client, "{\"extensions\":$extensions}")
                assertTrue(unknown.contains("PERSISTED_QUERY_NOT_FOUND"), unknown)
                assertFalse(unknown.contains("\"data\""), unknown)

                val registered = post(client, "{\"query\":\"$query\",\"extensions\":$extensions}")
                assertTrue(registered.contains("\"persistedHello\":\"world\""), registered)

                val byHash = post(client, "{\"extensions\":$extensions}")
                assertTrue(byHash.contains("\"persistedHello\":\"world\""), byHash)

                val mismatch = post(client, "{\"query\":\"{ persistedHello __typename }\",\"extensions\":$extensions}")
                assertTrue(mismatch.contains("PERSISTED_QUERY_HASH_MISMATCH"), mismatch)
            }
        }
    }

    @Test
    fun `a GET with the hash and no query reads the store`() {
        start("apq", null, PERSISTED_QUERIES_ENVIRONMENT).use { server ->
            server.applicationContext.createBean(HttpClient::class.java, server.url).use { client ->
                val uri = UriBuilder.of("/graphql").queryParam("extensions", extensions).build().toString()
                val unknown = client.toBlocking().retrieve(HttpRequest.GET<Any>(uri), String::class.java)
                assertTrue(unknown.contains("PERSISTED_QUERY_NOT_FOUND"), unknown)

                post(client, "{\"query\":\"$query\",\"extensions\":$extensions}")
                val served = client.toBlocking().retrieve(HttpRequest.GET<Any>(uri), String::class.java)
                assertTrue(served.contains("\"persistedHello\":\"world\""), served)
            }
        }
    }

    @Test
    fun `an allow-list from a file runs only its queries`() {
        start("allow-list", "classpath:persisted/allowed.json", PERSISTED_QUERIES_ENVIRONMENT).use { server ->
            server.applicationContext.createBean(HttpClient::class.java, server.url).use { client ->
                val known = post(client, "{\"extensions\":$extensions}")
                assertTrue(known.contains("\"persistedHello\":\"world\""), known)

                val text = post(client, "{\"query\":\"{ persistedHello __typename }\"}")
                assertTrue(text.contains("PERSISTED_QUERY_NOT_ALLOWED"), text)
                assertFalse(text.contains("world"), text)
            }
        }
    }

    @Test
    fun `an allow-list from a store bean runs only its queries`() {
        start("allow-list", null, PERSISTED_QUERIES_ENVIRONMENT, PERSISTED_QUERIES_STORE_ENVIRONMENT).use { server ->
            server.applicationContext.createBean(HttpClient::class.java, server.url).use { client ->
                val known = post(client, "{\"extensions\":$extensions}")
                assertTrue(known.contains("\"persistedHello\":\"world\""), known)

                val unknown = post(client, "{\"query\":\"$query\"}")
                assertTrue(unknown.contains("PERSISTED_QUERY_NOT_ALLOWED"), unknown)
            }
        }
    }
}
