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
package example.limits

import graphql.ExecutionResult
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.context.ApplicationContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import reactor.core.publisher.Mono
import java.util.concurrent.TimeUnit

// Runs on the JVM and as a native binary (nativeTest): the opt-ins for variables, a late answer and the Upload scalar.
class ServerLimitsTest {

    private lateinit var context: ApplicationContext

    @BeforeEach
    fun start() {
        context = ApplicationContext.run(
            mapOf<String, Any>(
                "micronaut.graphql.tools.execution.lenient-variables" to true,
                "micronaut.graphql.tools.execution.response-timeout" to "200ms",
                "micronaut.graphql.tools.upload.scalar.enabled" to false
            ),
            SERVER_LIMITS
        )
    }

    @AfterEach
    fun stop() {
        context.close()
    }

    private fun execute(query: String, variables: Map<String, Any>): ExecutionResult =
        Mono.from(context.getBean(GraphQLInvocation::class.java).invoke(GraphQLInvocationData(query, null, variables), null, null))
            .toFuture()
            .get(10, TimeUnit.SECONDS)!!

    @Test
    fun textsAreReadAsTheDeclaredTypes() {
        val result = execute(
            "query(\$count: Int!, \$flag: Boolean!) { looseEcho(count: \$count, flag: \$flag) }",
            mapOf("count" to "5", "flag" to "true")
        )

        assertTrue(result.errors.isEmpty(), result.errors.toString())
        assertEquals(mapOf("looseEcho" to "5 true"), result.getData<Map<String, Any>>())
    }

    @Test
    fun aLateAnswerIsATimeout() {
        val result = execute("{ looseSlow }", emptyMap())

        assertEquals("EXECUTION_TIMEOUT", result.errors[0].extensions!!["code"])
    }

    @Test
    fun theUploadScalarIsTheOneOfTheApplication() {
        val result = execute("{ looseFile(name: \"a.txt\") }", emptyMap())

        assertTrue(result.errors.isEmpty(), result.errors.toString())
        assertEquals(mapOf("looseFile" to "a.txt"), result.getData<Map<String, Any>>())
    }
}
