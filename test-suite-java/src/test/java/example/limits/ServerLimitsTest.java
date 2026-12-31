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
package example.limits;

import graphql.ExecutionResult;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.context.ApplicationContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Runs on the JVM and as a native binary (nativeTest): the opt-ins for variables, a late answer and the Upload scalar.
class ServerLimitsTest {

    private ApplicationContext context;

    @BeforeEach
    void start() {
        context = ApplicationContext.run(Map.of(
                "micronaut.graphql.tools.execution.lenient-variables", true,
                "micronaut.graphql.tools.execution.response-timeout", "200ms",
                "micronaut.graphql.tools.upload.scalar.enabled", false), LimitsFixtures.SERVER_LIMITS);
    }

    @AfterEach
    void stop() {
        context.close();
    }

    private ExecutionResult execute(String query, Map<String, Object> variables) throws Exception {
        return Mono.from(context.getBean(GraphQLInvocation.class).invoke(new GraphQLInvocationData(query, null, variables), null, null))
                .toFuture()
                .get(10, TimeUnit.SECONDS);
    }

    @Test
    void textsAreReadAsTheDeclaredTypes() throws Exception {
        ExecutionResult result = execute("query($count: Int!, $flag: Boolean!) { looseEcho(count: $count, flag: $flag) }",
                Map.of("count", "5", "flag", "true"));

        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        assertEquals(Map.of("looseEcho", "5 true"), result.getData());
    }

    @Test
    void aLateAnswerIsATimeout() throws Exception {
        ExecutionResult result = execute("{ looseSlow }", Map.of());

        assertEquals("EXECUTION_TIMEOUT", result.getErrors().get(0).getExtensions().get("code"));
    }

    @Test
    void theUploadScalarIsTheOneOfTheApplication() throws Exception {
        ExecutionResult result = execute("{ looseFile(name: \"a.txt\") }", Map.of());

        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        assertEquals(Map.of("looseFile", "a.txt"), result.getData());
    }
}
