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
package example.scalars;

import graphql.ExecutionResult;
import io.micronaut.context.ApplicationContext;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Runs on the JVM and as a native binary (nativeTest): the standard scalars of the scalars module, from the schema to the
// JSON of the response.
class ScalarsTest extends ScalarHandlingSpec {

    @Test
    void anUnknownScalarIdFailsTheStartup() {
        Map<String, Object> properties = Map.of("micronaut.graphql.tools.scalars.local-dat.enabled", false);
        Exception failure = assertThrows(Exception.class,
                () -> ApplicationContext.run(properties, ScalarsFixtures.DEFAULTS).close());
        assertTrue(rootMessages(failure).contains("micronaut.graphql.tools.scalars.local-dat"), failure.toString());
        assertTrue(rootMessages(failure).contains("local-date"), failure.toString());
    }

    @Test
    void aMisspelledPropertyOfAKnownScalarFailsTheStartup() {
        Map<String, Object> properties = Map.of("micronaut.graphql.tools.scalars.local-date.nmae", "Date");
        Exception failure = assertThrows(Exception.class,
                () -> ApplicationContext.run(properties, ScalarsFixtures.DEFAULTS).close());
        String messages = rootMessages(failure);
        assertTrue(messages.contains("micronaut.graphql.tools.scalars.local-date.nmae"), failure.toString());
        assertTrue(messages.contains("enabled, name, format"), failure.toString());
    }

    private static String rootMessages(Throwable failure) {
        StringBuilder messages = new StringBuilder();
        for (Throwable t = failure; t != null; t = t.getCause()) {
            messages.append(t.getMessage()).append('\n');
        }
        return messages.toString();
    }

    @Test
    void anInvalidValueIsAnErrorThatNamesTheScalar() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), ScalarsFixtures.DEFAULTS)) {
            ExecutionResult result = execute(context, "{ bookedOn(date: \"next week\") }", Map.of());
            assertFalse(result.getErrors().isEmpty());
            assertTrue(result.getErrors().get(0).getMessage().contains("LocalDate"), result.getErrors().toString());

            ExecutionResult variable = execute(context, "query ($d: Duration!) { elapsed(spent: $d) }",
                    Map.of("d", "90 minutes"));
            assertFalse(variable.getErrors().isEmpty());
            assertTrue(variable.getErrors().get(0).getMessage().contains("Duration"), variable.getErrors().toString());
        }
    }

    @Test
    void aJsonNumberThatCannotBeWrittenIsAnErrorThatNamesTheScalar() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), ScalarsFixtures.DEFAULTS)) {
            for (Object value : new Object[] {
                    Map.of("a", Double.NaN), Map.of("a", java.util.List.of(new java.math.BigDecimal("1e-10000"))),
                    java.util.List.of(new java.math.BigDecimal("1e10000"))}) {
                ExecutionResult result = execute(context, "query ($j: JSON) { payload(data: $j) }", Map.of("j", value));
                assertFalse(result.getErrors().isEmpty(), String.valueOf(value));
                assertTrue(result.getErrors().get(0).getMessage().contains("JSON"), result.getErrors().toString());
            }
            ExecutionResult literal = execute(context, "{ payload(data: {a: 1e10000}) }", Map.of());
            assertFalse(literal.getErrors().isEmpty());
            assertTrue(literal.getErrors().get(0).getMessage().contains("JSON"), literal.getErrors().toString());
        }
    }

}
