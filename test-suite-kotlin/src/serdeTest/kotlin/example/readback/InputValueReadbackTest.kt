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
package example.readback

import example.readback.standard.model.InputValueReadbackInput
import example.readback.standard.model.ReadbackChoice
import example.readback.standard.model.ReadbackChildInput
import example.readback.standard.model.ReadInputValuesVariables
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.serde.ObjectMapper
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.YearMonth
import java.util.Arrays

@MicronautTest
class InputValueReadbackTest(private val mapper: ObjectMapper) {

    @Test
    fun theDefaultStyleReadsTheThreeStatesAndRoundTripsTheWrittenJson() {
        val omitted = read("{}", InputValueReadbackInput::class.java)
        assertDefaultStates(omitted)
        assertEquals("{}", mapper.writeValueAsString(omitted))

        val explicitNulls = read(NULLS_JSON, InputValueReadbackInput::class.java)
        assertNullStates(explicitNulls)
        assertEquals(NULLS_JSON, mapper.writeValueAsString(explicitNulls))

        val values = read(VALUES_JSON, InputValueReadbackInput::class.java)
        assertValueStates(values)
        val expected = expectedStandard()
        assertEquals(expected, values)
        assertEquals(VALUES_JSON, mapper.writeValueAsString(values))
        assertEquals(expected, read(mapper.writeValueAsString(expected), InputValueReadbackInput::class.java))
    }

    @Test
    fun theLegacyStyleReadsTheThreeStatesAndRoundTripsTheWrittenJson() {
        val omitted = read("{}", example.readback.legacy.model.InputValueReadbackInput::class.java)
        assertDefaultStates(omitted)
        assertEquals("{}", mapper.writeValueAsString(omitted))

        val explicitNulls = read(NULLS_JSON, example.readback.legacy.model.InputValueReadbackInput::class.java)
        assertNullStates(explicitNulls)
        assertEquals(NULLS_JSON, mapper.writeValueAsString(explicitNulls))

        val values = read(VALUES_JSON, example.readback.legacy.model.InputValueReadbackInput::class.java)
        assertValueStates(values)
        val expected = expectedLegacy()
        assertEquals(expected, values)
        assertEquals(VALUES_JSON, mapper.writeValueAsString(values))
        assertEquals(expected, read(mapper.writeValueAsString(expected), example.readback.legacy.model.InputValueReadbackInput::class.java))
    }

    @Test
    fun variableRecordsReadBackInBothStyles() {
        val omitted = read("{}", ReadInputValuesVariables::class.java)
        assertEquals(InputValue.omitted<Any>(), omitted.input())
        assertEquals(InputValue.omitted<Any>(), omitted.limit())
        assertEquals("{}", mapper.writeValueAsString(omitted))
        val explicitNulls = read("{\"input\":null,\"limit\":null}", ReadInputValuesVariables::class.java)
        assertEquals(InputValue.nullValue<Any>(), explicitNulls.input())
        assertEquals(InputValue.nullValue<Any>(), explicitNulls.limit())
        assertEquals("{\"input\":null,\"limit\":null}", mapper.writeValueAsString(explicitNulls))
        val variablesJson = "{\"input\":$VALUES_JSON,\"limit\":9}"
        val values = read(variablesJson, ReadInputValuesVariables::class.java)
        assertEquals(InputValue.of(expectedStandard()), values.input())
        assertEquals(InputValue.of(9), values.limit())
        assertEquals(variablesJson, mapper.writeValueAsString(values))
        assertEquals(values, read(mapper.writeValueAsString(values), ReadInputValuesVariables::class.java))

        val legacyOmitted = read("{}", example.readback.legacy.model.ReadInputValuesQuery.Variables::class.java)
        assertEquals(InputValue.omitted<Any>(), legacyOmitted.input())
        assertEquals(InputValue.omitted<Any>(), legacyOmitted.limit())
        assertEquals("{}", mapper.writeValueAsString(legacyOmitted))
        val legacyNulls = read("{\"input\":null,\"limit\":null}", example.readback.legacy.model.ReadInputValuesQuery.Variables::class.java)
        assertEquals(InputValue.nullValue<Any>(), legacyNulls.input())
        assertEquals(InputValue.nullValue<Any>(), legacyNulls.limit())
        assertEquals("{\"input\":null,\"limit\":null}", mapper.writeValueAsString(legacyNulls))
        val legacyValues = read(variablesJson, example.readback.legacy.model.ReadInputValuesQuery.Variables::class.java)
        assertEquals(InputValue.of(expectedLegacy()), legacyValues.input())
        assertEquals(InputValue.of(9), legacyValues.limit())
        assertEquals(variablesJson, mapper.writeValueAsString(legacyValues))
        assertEquals(legacyValues, read(mapper.writeValueAsString(legacyValues), example.readback.legacy.model.ReadInputValuesQuery.Variables::class.java))
    }

    @Test
    fun aMalformedWireScalarFailsAfterTheSameInputReadsAValidMonth() {
        val valid = read("{\"month\":\"2024-03\"}", InputValueReadbackInput::class.java)
        assertEquals(InputValue.of(YearMonth.of(2024, 3)), valid.month())

        assertThrows(Exception::class.java) { read("{\"month\":\"March\"}", InputValueReadbackInput::class.java) }
    }

    @Test
    fun onlyASentNonNullValueHasAValue() {
        assertFalse(InputValue.omitted<String>().hasValue())
        assertFalse(InputValue.nullValue<String>().hasValue())
        assertTrue(InputValue.of("a").hasValue())
    }

    private fun <T> read(json: String, type: Class<T>): T = mapper.readValue(json, Argument.of(type))

    private fun assertDefaultStates(input: InputValueReadbackInput) {
        assertEquals(InputValue.omitted<Any>(), input.text())
        assertEquals(InputValue.omitted<Any>(), input.clear())
        assertEquals(InputValue.omitted<Any>(), input.missing())
        assertEquals(InputValue.omitted<Any>(), input.choice())
        assertEquals(InputValue.omitted<Any>(), input.nested())
        assertEquals(InputValue.omitted<Any>(), input.texts())
        assertEquals(InputValue.omitted<Any>(), input.choices())
        assertEquals(InputValue.omitted<Any>(), input.nestedList())
        assertEquals(InputValue.omitted<Any>(), input.month())
        assertEquals(InputValue.omitted<Any>(), input.months())
        assertEquals(InputValue.omitted<Any>(), input.defaulted())
    }

    private fun assertNullStates(input: InputValueReadbackInput) {
        assertEquals(InputValue.nullValue<Any>(), input.text())
        assertEquals(InputValue.nullValue<Any>(), input.clear())
        assertEquals(InputValue.nullValue<Any>(), input.missing())
        assertEquals(InputValue.nullValue<Any>(), input.choice())
        assertEquals(InputValue.nullValue<Any>(), input.nested())
        assertEquals(InputValue.nullValue<Any>(), input.texts())
        assertEquals(InputValue.nullValue<Any>(), input.choices())
        assertEquals(InputValue.nullValue<Any>(), input.nestedList())
        assertEquals(InputValue.nullValue<Any>(), input.month())
        assertEquals(InputValue.nullValue<Any>(), input.months())
        assertEquals(InputValue.nullValue<Any>(), input.defaulted())
    }

    private fun assertValueStates(input: InputValueReadbackInput) {
        assertEquals(InputValue.of("readback"), input.text())
        assertEquals(InputValue.nullValue<Any>(), input.clear())
        assertEquals(InputValue.omitted<Any>(), input.missing())
        assertEquals(InputValue.of(ReadbackChoice.FIRST), input.choice())
        assertEquals(InputValue.of(ReadbackChildInput(InputValue.of("nested"))), input.nested())
        assertEquals(InputValue.of(Arrays.asList("one", null, "two")), input.texts())
        assertEquals(InputValue.of(Arrays.asList(ReadbackChoice.FIRST, null, ReadbackChoice.SECOND)), input.choices())
        assertEquals(InputValue.of(Arrays.asList(ReadbackChildInput(InputValue.of("child")), null,
            ReadbackChildInput(InputValue.omitted()))), input.nestedList())
        assertEquals(InputValue.of(YearMonth.of(2024, 3)), input.month())
        assertEquals(InputValue.of(Arrays.asList(YearMonth.of(2024, 4), null)), input.months())
        assertEquals(InputValue.of(8), input.defaulted())
        assertEquals(InputValue.omitted<Any>(), input.nestedList().getRequired()[2]?.text())
    }

    private fun expectedStandard() = InputValueReadbackInput(
        InputValue.of("readback"), InputValue.nullValue(), InputValue.omitted(), InputValue.of(ReadbackChoice.FIRST),
        InputValue.of(ReadbackChildInput(InputValue.of("nested"))),
        InputValue.of(Arrays.asList("one", null, "two")),
        InputValue.of(Arrays.asList(ReadbackChoice.FIRST, null, ReadbackChoice.SECOND)),
        InputValue.of(Arrays.asList(ReadbackChildInput(InputValue.of("child")), null, ReadbackChildInput(InputValue.omitted()))),
        InputValue.of(YearMonth.of(2024, 3)), InputValue.of(Arrays.asList(YearMonth.of(2024, 4), null)), InputValue.of(8)
    )

    private fun expectedLegacy() = example.readback.legacy.model.InputValueReadbackInput(
        InputValue.of("readback"), InputValue.nullValue(), InputValue.omitted(),
        InputValue.of(example.readback.legacy.model.ReadbackChoice.FIRST),
        InputValue.of(example.readback.legacy.model.ReadbackChildInput(InputValue.of("nested"))),
        InputValue.of(Arrays.asList("one", null, "two")),
        InputValue.of(Arrays.asList(example.readback.legacy.model.ReadbackChoice.FIRST, null,
            example.readback.legacy.model.ReadbackChoice.SECOND)),
        InputValue.of(Arrays.asList(example.readback.legacy.model.ReadbackChildInput(InputValue.of("child")), null,
            example.readback.legacy.model.ReadbackChildInput(InputValue.omitted()))),
        InputValue.of(YearMonth.of(2024, 3)), InputValue.of(Arrays.asList(YearMonth.of(2024, 4), null)), InputValue.of(8)
    )

    private fun assertDefaultStates(input: example.readback.legacy.model.InputValueReadbackInput) {
        assertEquals(InputValue.omitted<Any>(), input.text())
        assertEquals(InputValue.omitted<Any>(), input.clear())
        assertEquals(InputValue.omitted<Any>(), input.missing())
        assertEquals(InputValue.omitted<Any>(), input.choice())
        assertEquals(InputValue.omitted<Any>(), input.nested())
        assertEquals(InputValue.omitted<Any>(), input.texts())
        assertEquals(InputValue.omitted<Any>(), input.choices())
        assertEquals(InputValue.omitted<Any>(), input.nestedList())
        assertEquals(InputValue.omitted<Any>(), input.month())
        assertEquals(InputValue.omitted<Any>(), input.months())
        assertEquals(InputValue.omitted<Any>(), input.defaulted())
    }

    private fun assertNullStates(input: example.readback.legacy.model.InputValueReadbackInput) {
        assertEquals(InputValue.nullValue<Any>(), input.text())
        assertEquals(InputValue.nullValue<Any>(), input.clear())
        assertEquals(InputValue.nullValue<Any>(), input.missing())
        assertEquals(InputValue.nullValue<Any>(), input.choice())
        assertEquals(InputValue.nullValue<Any>(), input.nested())
        assertEquals(InputValue.nullValue<Any>(), input.texts())
        assertEquals(InputValue.nullValue<Any>(), input.choices())
        assertEquals(InputValue.nullValue<Any>(), input.nestedList())
        assertEquals(InputValue.nullValue<Any>(), input.month())
        assertEquals(InputValue.nullValue<Any>(), input.months())
        assertEquals(InputValue.nullValue<Any>(), input.defaulted())
    }

    private fun assertValueStates(input: example.readback.legacy.model.InputValueReadbackInput) {
        assertEquals(InputValue.of("readback"), input.text())
        assertEquals(InputValue.nullValue<Any>(), input.clear())
        assertEquals(InputValue.omitted<Any>(), input.missing())
        assertEquals(InputValue.of(example.readback.legacy.model.ReadbackChoice.FIRST), input.choice())
        assertEquals(InputValue.of(example.readback.legacy.model.ReadbackChildInput(InputValue.of("nested"))), input.nested())
        assertEquals(InputValue.of(Arrays.asList("one", null, "two")), input.texts())
        assertEquals(InputValue.of(Arrays.asList(example.readback.legacy.model.ReadbackChoice.FIRST, null,
            example.readback.legacy.model.ReadbackChoice.SECOND)), input.choices())
        assertEquals(InputValue.of(Arrays.asList(example.readback.legacy.model.ReadbackChildInput(InputValue.of("child")), null,
            example.readback.legacy.model.ReadbackChildInput(InputValue.omitted()))), input.nestedList())
        assertEquals(InputValue.of(YearMonth.of(2024, 3)), input.month())
        assertEquals(InputValue.of(Arrays.asList(YearMonth.of(2024, 4), null)), input.months())
        assertEquals(InputValue.of(8), input.defaulted())
        assertEquals(InputValue.omitted<Any>(), input.nestedList().getRequired()[2]?.text())
    }

    companion object {
        private const val VALUES_JSON =
            """{"text":"readback","clear":null,"choice":"FIRST","nested":{"text":"nested"},""" +
            """"texts":["one",null,"two"],"choices":["FIRST",null,"SECOND"],""" +
            """"nestedList":[{"text":"child"},null,{}],"month":"2024-03","months":["2024-04",null],"defaulted":8}"""
        private const val NULLS_JSON =
            """{"text":null,"clear":null,"missing":null,"choice":null,"nested":null,"texts":null,""" +
            """"choices":null,"nestedList":null,"month":null,"months":null,"defaulted":null}"""
    }
}
