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
package example.executioninput

import io.micronaut.context.ApplicationContext
import io.micronaut.http.HttpRequest
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.runtime.server.EmbeddedServer
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Runs on the JVM and as a native binary (nativeTest): a GraphQLExecutionInputContributor sets the locale, the execution id
// and the root of an HTTP POST, and the resolvers read them back.
class ExecutionInputContributorTest {

    @Test
    fun `the contributor sets the locale, the execution id and the root that the resolvers read`() {
        ApplicationContext.run(EmbeddedServer::class.java, mapOf<String, Any>("micronaut.server.port" to -1), EXECUTION_INPUT_ENVIRONMENT).use { server ->
            server.applicationContext.createBean(HttpClient::class.java, server.url).use { client ->
                val response = client.toBlocking().retrieve(
                    HttpRequest.POST("/graphql", "{\"query\":\"{ inputLocale inputExecutionId inputRoot }\"}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Correlation-Id", "corr-1"),
                    String::class.java
                )

                assertTrue(response.contains("\"inputLocale\":\"fr-CA\""), response)
                assertTrue(response.contains("\"inputExecutionId\":\"corr-1\""), response)
                assertTrue(response.contains("\"inputRoot\":\"root-HTTP\""), response)
            }
        }
    }
}
