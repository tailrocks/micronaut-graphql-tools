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
package example.readback;

import example.readback.standard.model.InputValueReadbackInput;
import example.readback.standard.model.ReadbackChoice;
import example.readback.standard.model.ReadbackChildInput;
import example.readback.standard.model.ReadInputValuesVariables;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.YearMonth;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@MicronautTest
class InputValueReadbackTest {

    private static final String VALUES_JSON = "{\"text\":\"readback\",\"clear\":null,\"choice\":\"FIRST\",\"nested\":{\"text\":\"nested\"},"
            + "\"texts\":[\"one\",null,\"two\"],\"choices\":[\"FIRST\",null,\"SECOND\"],"
            + "\"nestedList\":[{\"text\":\"child\"},null,{}],\"month\":\"2024-03\","
            + "\"months\":[\"2024-04\",null],\"defaulted\":8}";
    private static final String NULLS_JSON = "{\"text\":null,\"clear\":null,\"missing\":null,\"choice\":null,\"nested\":null,\"texts\":null,"
            + "\"choices\":null,\"nestedList\":null,\"month\":null,\"months\":null,\"defaulted\":null}";

    @Inject
    ObjectMapper mapper;

    @Test
    void theDefaultStyleReadsTheThreeStatesAndRoundTripsTheWrittenJson() throws IOException {
        InputValueReadbackInput omitted = read("{}", InputValueReadbackInput.class);
        assertDefaultStates(omitted);
        assertEquals("{}", mapper.writeValueAsString(omitted));

        InputValueReadbackInput explicitNulls = read(NULLS_JSON, InputValueReadbackInput.class);
        assertNullStates(explicitNulls);
        assertEquals(NULLS_JSON, mapper.writeValueAsString(explicitNulls));

        InputValueReadbackInput values = read(VALUES_JSON, InputValueReadbackInput.class);
        assertValueStates(values);
        InputValueReadbackInput expected = expectedStandard();
        assertEquals(expected, values);
        assertEquals(VALUES_JSON, mapper.writeValueAsString(values));
        assertEquals(expected, read(mapper.writeValueAsString(expected), InputValueReadbackInput.class));
    }

    @Test
    void theLegacyStyleReadsTheThreeStatesAndRoundTripsTheWrittenJson() throws IOException {
        example.readback.legacy.model.InputValueReadbackInput omitted = read("{}",
                example.readback.legacy.model.InputValueReadbackInput.class);
        assertDefaultStates(omitted);
        assertEquals("{}", mapper.writeValueAsString(omitted));

        example.readback.legacy.model.InputValueReadbackInput explicitNulls = read(NULLS_JSON,
                example.readback.legacy.model.InputValueReadbackInput.class);
        assertNullStates(explicitNulls);
        assertEquals(NULLS_JSON, mapper.writeValueAsString(explicitNulls));

        example.readback.legacy.model.InputValueReadbackInput values = read(VALUES_JSON,
                example.readback.legacy.model.InputValueReadbackInput.class);
        assertValueStates(values);
        example.readback.legacy.model.InputValueReadbackInput expected = expectedLegacy();
        assertEquals(expected, values);
        assertEquals(VALUES_JSON, mapper.writeValueAsString(values));
        assertEquals(expected, read(mapper.writeValueAsString(expected),
                example.readback.legacy.model.InputValueReadbackInput.class));
    }

    @Test
    void variableRecordsReadBackInBothStyles() throws IOException {
        ReadInputValuesVariables omitted = read("{}", ReadInputValuesVariables.class);
        assertEquals(InputValue.omitted(), omitted.input());
        assertEquals(InputValue.omitted(), omitted.limit());
        assertEquals("{}", mapper.writeValueAsString(omitted));
        ReadInputValuesVariables explicitNulls = read("{\"input\":null,\"limit\":null}", ReadInputValuesVariables.class);
        assertEquals(InputValue.nullValue(), explicitNulls.input());
        assertEquals(InputValue.nullValue(), explicitNulls.limit());
        assertEquals("{\"input\":null,\"limit\":null}", mapper.writeValueAsString(explicitNulls));
        String variablesJson = "{\"input\":" + VALUES_JSON + ",\"limit\":9}";
        ReadInputValuesVariables values = read(variablesJson, ReadInputValuesVariables.class);
        assertEquals(InputValue.of(expectedStandard()), values.input());
        assertEquals(InputValue.of(9), values.limit());
        assertEquals(variablesJson, mapper.writeValueAsString(values));
        assertEquals(values, read(mapper.writeValueAsString(values), ReadInputValuesVariables.class));

        example.readback.legacy.model.ReadInputValuesQuery.Variables legacyOmitted = read("{}",
                example.readback.legacy.model.ReadInputValuesQuery.Variables.class);
        assertEquals(InputValue.omitted(), legacyOmitted.input());
        assertEquals(InputValue.omitted(), legacyOmitted.limit());
        assertEquals("{}", mapper.writeValueAsString(legacyOmitted));
        example.readback.legacy.model.ReadInputValuesQuery.Variables legacyNulls = read("{\"input\":null,\"limit\":null}",
                example.readback.legacy.model.ReadInputValuesQuery.Variables.class);
        assertEquals(InputValue.nullValue(), legacyNulls.input());
        assertEquals(InputValue.nullValue(), legacyNulls.limit());
        assertEquals("{\"input\":null,\"limit\":null}", mapper.writeValueAsString(legacyNulls));
        example.readback.legacy.model.ReadInputValuesQuery.Variables legacyValues = read(variablesJson,
                example.readback.legacy.model.ReadInputValuesQuery.Variables.class);
        assertEquals(InputValue.of(expectedLegacy()), legacyValues.input());
        assertEquals(InputValue.of(9), legacyValues.limit());
        assertEquals(variablesJson, mapper.writeValueAsString(legacyValues));
        assertEquals(legacyValues, read(mapper.writeValueAsString(legacyValues),
                example.readback.legacy.model.ReadInputValuesQuery.Variables.class));
    }

    @Test
    void aMalformedWireScalarFailsAfterTheSameInputReadsAValidMonth() throws IOException {
        InputValueReadbackInput valid = read("{\"month\":\"2024-03\"}", InputValueReadbackInput.class);
        assertEquals(InputValue.of(YearMonth.of(2024, 3)), valid.month());

        assertThrows(Exception.class, () -> read("{\"month\":\"March\"}", InputValueReadbackInput.class));
    }

    @Test
    void onlyASentNonNullValueHasAValue() {
        assertFalse(InputValue.omitted().hasValue());
        assertFalse(InputValue.nullValue().hasValue());
        assertTrue(InputValue.of("a").hasValue());
    }

    private <T> T read(String json, Class<T> type) throws IOException {
        return mapper.readValue(json, Argument.of(type));
    }

    private static void assertDefaultStates(InputValueReadbackInput input) {
        assertEquals(InputValue.omitted(), input.text());
        assertEquals(InputValue.omitted(), input.clear());
        assertEquals(InputValue.omitted(), input.missing());
        assertEquals(InputValue.omitted(), input.choice());
        assertEquals(InputValue.omitted(), input.nested());
        assertEquals(InputValue.omitted(), input.texts());
        assertEquals(InputValue.omitted(), input.choices());
        assertEquals(InputValue.omitted(), input.nestedList());
        assertEquals(InputValue.omitted(), input.month());
        assertEquals(InputValue.omitted(), input.months());
        assertEquals(InputValue.omitted(), input.defaulted());
    }

    private static void assertNullStates(InputValueReadbackInput input) {
        assertEquals(InputValue.nullValue(), input.text());
        assertEquals(InputValue.nullValue(), input.clear());
        assertEquals(InputValue.nullValue(), input.missing());
        assertEquals(InputValue.nullValue(), input.choice());
        assertEquals(InputValue.nullValue(), input.nested());
        assertEquals(InputValue.nullValue(), input.texts());
        assertEquals(InputValue.nullValue(), input.choices());
        assertEquals(InputValue.nullValue(), input.nestedList());
        assertEquals(InputValue.nullValue(), input.month());
        assertEquals(InputValue.nullValue(), input.months());
        assertEquals(InputValue.nullValue(), input.defaulted());
    }

    private static void assertValueStates(InputValueReadbackInput input) {
        assertEquals(InputValue.of("readback"), input.text());
        assertEquals(InputValue.nullValue(), input.clear());
        assertEquals(InputValue.omitted(), input.missing());
        assertEquals(InputValue.of(ReadbackChoice.FIRST), input.choice());
        assertEquals(InputValue.of(new ReadbackChildInput(InputValue.of("nested"))), input.nested());
        assertEquals(InputValue.of(Arrays.asList("one", null, "two")), input.texts());
        assertEquals(InputValue.of(Arrays.asList(ReadbackChoice.FIRST, null, ReadbackChoice.SECOND)), input.choices());
        assertEquals(InputValue.of(Arrays.asList(new ReadbackChildInput(InputValue.of("child")), null,
                new ReadbackChildInput(InputValue.omitted()))), input.nestedList());
        assertEquals(InputValue.of(YearMonth.of(2024, 3)), input.month());
        assertEquals(InputValue.of(Arrays.asList(YearMonth.of(2024, 4), null)), input.months());
        assertEquals(InputValue.of(8), input.defaulted());
        assertEquals(InputValue.omitted(), input.nestedList().getRequired().get(2).text());
    }

    private static InputValueReadbackInput expectedStandard() {
        return new InputValueReadbackInput(InputValue.of("readback"), InputValue.nullValue(), InputValue.omitted(),
                InputValue.of(ReadbackChoice.FIRST),
                InputValue.of(new ReadbackChildInput(InputValue.of("nested"))), InputValue.of(Arrays.asList("one", null, "two")),
                InputValue.of(Arrays.asList(ReadbackChoice.FIRST, null, ReadbackChoice.SECOND)),
                InputValue.of(Arrays.asList(new ReadbackChildInput(InputValue.of("child")), null,
                        new ReadbackChildInput(InputValue.omitted()))), InputValue.of(YearMonth.of(2024, 3)),
                InputValue.of(Arrays.asList(YearMonth.of(2024, 4), null)), InputValue.of(8));
    }

    private static example.readback.legacy.model.InputValueReadbackInput expectedLegacy() {
        return new example.readback.legacy.model.InputValueReadbackInput(InputValue.of("readback"), InputValue.nullValue(), InputValue.omitted(),
                InputValue.of(example.readback.legacy.model.ReadbackChoice.FIRST),
                InputValue.of(new example.readback.legacy.model.ReadbackChildInput(InputValue.of("nested"))),
                InputValue.of(Arrays.asList("one", null, "two")),
                InputValue.of(Arrays.asList(example.readback.legacy.model.ReadbackChoice.FIRST, null,
                        example.readback.legacy.model.ReadbackChoice.SECOND)),
                InputValue.of(Arrays.asList(new example.readback.legacy.model.ReadbackChildInput(InputValue.of("child")), null,
                        new example.readback.legacy.model.ReadbackChildInput(InputValue.omitted()))),
                InputValue.of(YearMonth.of(2024, 3)), InputValue.of(Arrays.asList(YearMonth.of(2024, 4), null)), InputValue.of(8));
    }

    private static void assertDefaultStates(example.readback.legacy.model.InputValueReadbackInput input) {
        assertEquals(InputValue.omitted(), input.text());
        assertEquals(InputValue.omitted(), input.clear());
        assertEquals(InputValue.omitted(), input.missing());
        assertEquals(InputValue.omitted(), input.choice());
        assertEquals(InputValue.omitted(), input.nested());
        assertEquals(InputValue.omitted(), input.texts());
        assertEquals(InputValue.omitted(), input.choices());
        assertEquals(InputValue.omitted(), input.nestedList());
        assertEquals(InputValue.omitted(), input.month());
        assertEquals(InputValue.omitted(), input.months());
        assertEquals(InputValue.omitted(), input.defaulted());
    }

    private static void assertNullStates(example.readback.legacy.model.InputValueReadbackInput input) {
        assertEquals(InputValue.nullValue(), input.text());
        assertEquals(InputValue.nullValue(), input.clear());
        assertEquals(InputValue.nullValue(), input.missing());
        assertEquals(InputValue.nullValue(), input.choice());
        assertEquals(InputValue.nullValue(), input.nested());
        assertEquals(InputValue.nullValue(), input.texts());
        assertEquals(InputValue.nullValue(), input.choices());
        assertEquals(InputValue.nullValue(), input.nestedList());
        assertEquals(InputValue.nullValue(), input.month());
        assertEquals(InputValue.nullValue(), input.months());
        assertEquals(InputValue.nullValue(), input.defaulted());
    }

    private static void assertValueStates(example.readback.legacy.model.InputValueReadbackInput input) {
        assertEquals(InputValue.of("readback"), input.text());
        assertEquals(InputValue.nullValue(), input.clear());
        assertEquals(InputValue.omitted(), input.missing());
        assertEquals(InputValue.of(example.readback.legacy.model.ReadbackChoice.FIRST), input.choice());
        assertEquals(InputValue.of(new example.readback.legacy.model.ReadbackChildInput(InputValue.of("nested"))), input.nested());
        assertEquals(InputValue.of(Arrays.asList("one", null, "two")), input.texts());
        assertEquals(InputValue.of(Arrays.asList(example.readback.legacy.model.ReadbackChoice.FIRST, null,
                example.readback.legacy.model.ReadbackChoice.SECOND)), input.choices());
        assertEquals(InputValue.of(Arrays.asList(new example.readback.legacy.model.ReadbackChildInput(InputValue.of("child")), null,
                new example.readback.legacy.model.ReadbackChildInput(InputValue.omitted()))), input.nestedList());
        assertEquals(InputValue.of(YearMonth.of(2024, 3)), input.month());
        assertEquals(InputValue.of(Arrays.asList(YearMonth.of(2024, 4), null)), input.months());
        assertEquals(InputValue.of(8), input.defaulted());
        assertEquals(InputValue.omitted(), input.nestedList().getRequired().get(2).text());
    }
}
