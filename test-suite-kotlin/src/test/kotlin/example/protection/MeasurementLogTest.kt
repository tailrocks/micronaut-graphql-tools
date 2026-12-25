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
package example.protection

import io.micronaut.context.ApplicationContext
import io.micronaut.http.HttpRequest
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.runtime.server.EmbeddedServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

/** A `GraphQLProtectionListener` bean hears what each operation measures and what a limit rejects. */
class MeasurementLogTest {

    @Test
    fun `a listener hears the numbers and the rejection`() {
        val properties = mapOf<String, Any>("micronaut.server.port" to -1, "micronaut.graphql.tools.protection.max-complexity" to 2)
        ApplicationContext.run(EmbeddedServer::class.java, properties, MEASUREMENT_LOG).use { server ->
            server.applicationContext.createBean(HttpClient::class.java, server.url).use { client ->
                post(client, "query Small { allBooks { id } }")
                val large = post(client, "query Large { allBooks { id title } }")

                assertFalse(large.contains("\"data\""), large)
                assertEquals(
                    listOf(
                        "measured Small depth=2 complexity=2",
                        "measured Large depth=2 complexity=3",
                        "rejected Large max-complexity=2"
                    ),
                    server.applicationContext.getBean(MeasurementLog::class.java).lines()
                )
            }
        }
    }

    private fun post(client: HttpClient, query: String): String = client.toBlocking().retrieve(
        HttpRequest.POST("/graphql", mapOf("query" to query)).contentType(MediaType.APPLICATION_JSON), String::class.java
    )

}
