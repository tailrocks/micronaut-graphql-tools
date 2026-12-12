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
package example.transport

import example.client.RequestRecorder
import example.codegen.legacy.model.AllBooksQuery
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * The cookies of the library on the JDK HTTP transport: the library's cookie jar is the only store, so a session replays the cookie that a
 * response set once, and a client without a session replays none. The server sets the cookie through the `X-Test-Set-Cookie` response filter
 * of [example.client.LegacyEnvelopeTest]. Runs only when the task selects the JDK transport (serdeTestJdk, nativeSerdeJdkTest). It is not a guide example, so it lives outside `example.client`; it runs
 * in the Java and Kotlin suites because each builds its own native image with the reflection metadata of the JDK transport.
 */
@MicronautTest
class JdkTransportCookiesTest(
    @GraphQLClient("/") private val http: GraphQLHttpClient,
    private val recorder: RequestRecorder
) {

    @BeforeEach
    fun onlyOnTheJdkTransport() {
        assumeTrue("jdk" == System.getProperty("graphql.test.http-client"), "the JDK HTTP transport is selected by the task")
    }

    @Test
    fun aSessionSendsTheCookieThatAResponseSetExactlyOnce() {
        val session = http.newSession()
        val operation = AllBooksQuery.builder().build()

        session.executeBlocking(operation) { it.header("X-Test-Set-Cookie", SET_COOKIE) }
        session.executeBlocking(operation)
        assertEquals(listOf("sid=a"), recorder.headers("Cookie"))

        session.executeBlocking(operation)
        assertEquals(listOf("sid=a"), recorder.headers("Cookie"))
    }

    @Test
    fun aClientWithoutASessionSendsNoCookieAfterTheServerSetOne() {
        val operation = AllBooksQuery.builder().build()

        http.executeBlocking(operation) { it.header("X-Test-Set-Cookie", SET_COOKIE) }
        http.executeBlocking(operation)
        assertEquals(emptyList<String>(), recorder.headers("Cookie"))
    }

    private companion object {
        const val SET_COOKIE = "sid=a; Path=/"
    }
}
