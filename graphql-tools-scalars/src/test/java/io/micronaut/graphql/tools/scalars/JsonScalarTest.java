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
package io.micronaut.graphql.tools.scalars;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.ArrayValue;
import graphql.language.BooleanValue;
import graphql.language.FloatValue;
import graphql.language.IntValue;
import graphql.language.NullValue;
import graphql.language.ObjectField;
import graphql.language.ObjectValue;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.language.VariableReference;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.scalars.internal.json.JsonCoercing;
import io.micronaut.json.JsonMapper;
import jakarta.inject.Singleton;
import org.intellij.lang.annotations.Language;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.DoubleAdder;
import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The JSON scalar: values that are JSON pass through, anything else is converted by Micronaut Serialization. */
class JsonScalarTest extends AbstractScalarsTest {

    static final String SPEC_NAME = "JsonScalarSpec";
    static final GraphQLContext CONTEXT = GraphQLContext.getDefault();

    @Language("GraphQL")
    static final String SCHEMA = """
            scalar JSON
            schema { query: Query }
            type Query {
              echo(data: JSON): JSON
              settings(data: JSON!): String!
            }
            """;

    /**
     * An ordered map that may hold null values, as a Groovy map literal does.
     *
     * @param keysAndValues the keys, each followed by its value
     * @return the map
     */
    static Map<String, Object> map(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return map;
    }

    static List<Object> list(Object... items) {
        return new ArrayList<>(Arrays.asList(items));
    }

    static Map<String, Object> cyclicMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("self", map);
        return map;
    }

    static List<Object> cyclicList() {
        List<Object> list = new ArrayList<>();
        list.add(list);
        return list;
    }

    /** A LongAdder with a value, as a subclass, so that the coercion sees a subclass of the JDK type. */
    static final class SeededLongAdder extends LongAdder {

        SeededLongAdder(long value) {
            add(value);
        }

    }

    /** A number that is not one of the JDK types; its decimal text is its exact value. */
    static class Fraction extends Number {

        private static final long serialVersionUID = 1L;

        private final String text;

        Fraction(String text) {
            this.text = text;
        }

        @Override
        public int intValue() {
            return 0;
        }

        @Override
        public long longValue() {
            return 0L;
        }

        @Override
        public float floatValue() {
            return 0f;
        }

        @Override
        public double doubleValue() {
            return 0.5d;
        }

        @Override
        public String toString() {
            return text;
        }

    }

    /**
     * Compares as Groovy's == does: numbers by their value, so 2.50 and 2.5 are equal.
     *
     * @param expected the expected decimal
     * @param actual the decimal that the coercion returned
     */
    static void assertDecimal(BigDecimal expected, Object actual) {
        assertTrue(actual instanceof BigDecimal, "expected a BigDecimal but was " + actual);
        assertEquals(0, expected.compareTo((BigDecimal) actual));
    }

    static Stream<Arguments> nonFiniteNumbers() {
        return Stream.of(
                Arguments.of(Double.NaN),
                Arguments.of(Double.POSITIVE_INFINITY),
                Arguments.of(Float.NEGATIVE_INFINITY)
        );
    }

    static Stream<Arguments> nonFiniteNumbersNestedInMapsOrLists() {
        return Stream.of(
                Arguments.of(map("a", Double.NaN)),
                Arguments.of(map("a", list(1, map("b", Double.POSITIVE_INFINITY)))),
                Arguments.of(list(1, Float.NEGATIVE_INFINITY)),
                Arguments.of(list(list(2, list(Float.NaN)))),
                Arguments.of(map("a", map("b", map("c", list(Double.NaN)))))
        );
    }

    static Stream<Arguments> nonFiniteVariables() {
        return Stream.of(
                Arguments.of(Double.NaN),
                Arguments.of(map("a", Double.POSITIVE_INFINITY)),
                Arguments.of(list(1, map("b", Float.NaN))),
                Arguments.of(map("a", list(list(Double.NEGATIVE_INFINITY))))
        );
    }

    static Stream<String> underflowingLiterals() {
        return Stream.of("1e-10000", "-1e-10000", "2.4e-324", "-2.4e-324", "1e-400");
    }

    static Stream<Arguments> zeroAndSubnormalLiterals() {
        return Stream.of(
                Arguments.of("0.0", 0.0d),
                Arguments.of("0e5", 0.0d),
                Arguments.of("0e-10000", 0.0d),
                Arguments.of("2.5e-324", Double.MIN_VALUE),
                Arguments.of("4.9e-324", Double.MIN_VALUE),
                Arguments.of("1e-323", 1e-323d),
                Arguments.of("2.5", 2.5d)
        );
    }

    static Stream<Object> underflowingOrOverflowingVariables() {
        return Stream.of(
                new BigDecimal("1e-10000"),
                map("a", new BigDecimal("2.4e-324")),
                list(list(new BigDecimal("-1e-10000"))),
                new BigDecimal("1e10000")
        );
    }

    static Stream<Object> acceptedVariables() {
        return Stream.of(
                new BigDecimal("0.0"),
                new BigDecimal("0e5"),
                map("a", new BigDecimal("2.5e-324")),
                4.9e-324d,
                1.5d,
                "x"
        );
    }

    static Stream<Arguments> integralNumbers() {
        return Stream.of(
                Arguments.of(new AtomicLong(Long.MAX_VALUE), BigInteger.valueOf(Long.MAX_VALUE)),
                Arguments.of(new AtomicLong(9007199254740993L), BigInteger.valueOf(9007199254740993L)),
                Arguments.of(new AtomicLong(Long.MIN_VALUE), BigInteger.valueOf(Long.MIN_VALUE)),
                Arguments.of(new AtomicInteger(Integer.MAX_VALUE), BigInteger.valueOf(Integer.MAX_VALUE)),
                Arguments.of(new SeededLongAdder(9007199254740993L), BigInteger.valueOf(9007199254740993L)),
                Arguments.of(Long.MAX_VALUE, BigInteger.valueOf(Long.MAX_VALUE)),
                Arguments.of(Integer.MIN_VALUE, BigInteger.valueOf(Integer.MIN_VALUE)),
                Arguments.of((short) 7, BigInteger.valueOf(7)),
                Arguments.of((byte) -3, BigInteger.valueOf(-3)),
                Arguments.of(new BigInteger("123456789012345678901234567890"), new BigInteger("123456789012345678901234567890"))
        );
    }

    static Stream<Arguments> decimalsOutOfRange() {
        return Stream.of(
                Arguments.of(new BigDecimal("1e-10000")),
                Arguments.of(map("a", list(new BigDecimal("1e10000"))))
        );
    }

    static Stream<Arguments> cyclicContainers() {
        return Stream.of(
                Arguments.of("map", (Supplier<Object>) JsonScalarTest::cyclicMap),
                Arguments.of("list", (Supplier<Object>) JsonScalarTest::cyclicList)
        );
    }

    @Requires(property = "spec.name", value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    @SuppressWarnings("rawtypes")
    static class Query {

        Object echo(Object data) {
            return data;
        }

        String settings(Map data) {
            return data.toString();
        }

    }

    @Test
    void theMapperThatTheScalarUsesIsTheMicronautSerializationOne() {
        startContext(SCHEMA, SPEC_NAME);

        assertTrue(applicationContext.getBean(JsonMapper.class).getClass().getName().startsWith("io.micronaut.serde"));
    }

    @Test
    void valuesThatAreJsonAlreadyComeBackAsTheSameObjects() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> {
            throw new IllegalStateException("no mapper needed");
        });
        Map<String, Object> map = map("a", 1);
        List<Object> list = list(1, 2);

        assertSame(map, coercing.serialize(map, CONTEXT, Locale.ROOT));
        assertSame(list, coercing.serialize(list, CONTEXT, Locale.ROOT));
        assertEquals("x", coercing.serialize("x", CONTEXT, Locale.ROOT));
        assertEquals(5, coercing.serialize(5, CONTEXT, Locale.ROOT));
        assertEquals(true, coercing.serialize(true, CONTEXT, Locale.ROOT));
        assertSame(map, coercing.parseValue(map, CONTEXT, Locale.ROOT));
    }

    @Test
    void aValueThatNeedsTheMapperFailsAsASerializeErrorWhenThereIsNone() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> {
            throw new IllegalStateException("no JsonMapper bean");
        });

        assertThrows(CoercingSerializeException.class, () -> coercing.serialize(new Object(), CONTEXT, Locale.ROOT));
    }

    @Test
    void literalsBecomeJavaValuesIntegersKeepTheirWidthFloatsAreDoublesVariablesAreResolved() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);
        ObjectValue literal = ObjectValue.newObjectValue()
                .objectField(new ObjectField("n", NullValue.of()))
                .objectField(new ObjectField("s", StringValue.of("x")))
                .objectField(new ObjectField("b", BooleanValue.of(true)))
                .objectField(new ObjectField("i", IntValue.of(7)))
                .objectField(new ObjectField("l", new IntValue(BigInteger.valueOf(Integer.MAX_VALUE + 1L))))
                .objectField(new ObjectField("big", new IntValue(new BigInteger("123456789012345678901234567890"))))
                .objectField(new ObjectField("f", new FloatValue(new BigDecimal("2.5"))))
                .objectField(new ObjectField("a", ArrayValue.newArrayValue().value(IntValue.of(1)).value(StringValue.of("y")).build()))
                .objectField(new ObjectField("v", new VariableReference("who")))
                .build();

        Object value = coercing.parseLiteral(literal, CoercedVariables.of(map("who", "me")), CONTEXT, Locale.ROOT);

        assertEquals(map("n", null, "s", "x", "b", true, "i", 7, "l", 2147483648L,
                "big", new BigInteger("123456789012345678901234567890"), "f", 2.5d, "a", list(1, "y"), "v", "me"), value);
        assertInstanceOf(Integer.class, ((Map<?, ?>) value).get("i"));
        assertInstanceOf(Long.class, ((Map<?, ?>) value).get("l"));
    }

    @Test
    void valueToLiteralKeepsTheJsonTypesObjectsListsBooleansNumbersStringsAndNull() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        Value<?> literal = coercing.valueToLiteral(map("a", 1, "b", list(true, "x", 1.5d, null), "c", map("d", 3L)),
                CONTEXT, Locale.ROOT);

        assertTrue(literal instanceof ObjectValue);
        Map<String, Value<?>> fields = new LinkedHashMap<>();
        for (ObjectField field : ((ObjectValue) literal).getObjectFields()) {
            fields.put(field.getName(), field.getValue());
        }
        assertTrue(fields.get("a") instanceof IntValue);
        assertEquals(BigInteger.ONE, ((IntValue) fields.get("a")).getValue());
        assertTrue(fields.get("b") instanceof ArrayValue);
        List<Object> classes = new ArrayList<>();
        for (Value<?> item : ((ArrayValue) fields.get("b")).getValues()) {
            classes.add(item.getClass());
        }
        assertEquals(Arrays.asList(BooleanValue.class, StringValue.class, FloatValue.class, NullValue.class), classes);
        assertTrue(fields.get("c") instanceof ObjectValue);
    }

    @ParameterizedTest(name = "a number that is not finite ({0}) is a serialize error")
    @MethodSource("nonFiniteNumbers")
    void aNumberThatIsNotFiniteIsASerializeError(Object value) {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        assertThrows(CoercingSerializeException.class, () -> coercing.serialize(value, CONTEXT, Locale.ROOT));
    }

    @Test
    void aFloatLiteralOutsideTheRangeOfADoubleIsRefusedInsteadOfReadAsInfinity() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        assertThrows(CoercingParseLiteralException.class, () -> coercing.parseLiteral(
                FloatValue.newFloatValue(new BigDecimal("1e10000")).build(), CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT));
    }

    @ParameterizedTest(name = "a number that is not finite nested in a map or a list ({0}) is a serialize error")
    @MethodSource("nonFiniteNumbersNestedInMapsOrLists")
    void aNumberThatIsNotFiniteNestedInAMapOrAListIsASerializeError(Object value) {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        CoercingSerializeException e = assertThrows(CoercingSerializeException.class,
                () -> coercing.serialize(value, CONTEXT, Locale.ROOT));
        assertTrue(e.getMessage().contains("not finite"));
    }

    @Test
    void aNestedFiniteNumberIsSerializedAsItIs() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);
        Map<String, Object> value = map("a", list(1, 2.5d, map("b", 3f, "c", new BigDecimal("1e-10000"))));

        assertSame(value, coercing.serialize(value, CONTEXT, Locale.ROOT));
    }

    @ParameterizedTest(name = "a number that is not finite nested in a variable value ({0}) is a parse error")
    @MethodSource("nonFiniteVariables")
    void aNumberThatIsNotFiniteNestedInAVariableValueIsAParseError(Object value) {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        assertThrows(CoercingParseValueException.class, () -> coercing.parseValue(value, CONTEXT, Locale.ROOT));
    }

    @Test
    void aNestedNumberThatIsNotFiniteCannotBecomeALiteral() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        assertThrows(CoercingParseValueException.class,
                () -> coercing.valueToLiteral(map("a", list(1, Double.NaN)), CONTEXT, Locale.ROOT));
    }

    @ParameterizedTest(name = "a float literal that underflows to zero ({0}) is refused, in a literal and in a nested literal")
    @MethodSource("underflowingLiterals")
    void aFloatLiteralThatUnderflowsToZeroIsRefusedInALiteralAndInANestedLiteral(String text) {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);
        FloatValue number = FloatValue.newFloatValue(new BigDecimal(text)).build();

        assertThrows(CoercingParseLiteralException.class, () -> {
            coercing.parseLiteral(number, CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT);
            coercing.parseLiteral(ArrayValue.newArrayValue().value(number).build(), CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT);
        });
    }

    @ParameterizedTest(name = "a float literal that is zero or reaches the smallest subnormal double ({0}) is accepted")
    @MethodSource("zeroAndSubnormalLiterals")
    void aFloatLiteralThatIsZeroOrReachesTheSmallestSubnormalDoubleIsAccepted(String text, Object expected) {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        assertEquals(expected, coercing.parseLiteral(FloatValue.newFloatValue(new BigDecimal(text)).build(),
                CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT));
    }

    @ParameterizedTest(name = "a variable that underflows to zero or overflows is refused, also when nested ({0})")
    @MethodSource("underflowingOrOverflowingVariables")
    void aVariableThatUnderflowsToZeroOrOverflowsIsRefusedAlsoWhenNested(Object value) {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        assertThrows(CoercingParseValueException.class, () -> coercing.parseValue(value, CONTEXT, Locale.ROOT));
    }

    @ParameterizedTest(name = "a variable that is zero or the smallest subnormal double is accepted ({0})")
    @MethodSource("acceptedVariables")
    void aVariableThatIsZeroOrTheSmallestSubnormalDoubleIsAccepted(Object value) {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        assertSame(value, coercing.parseValue(value, CONTEXT, Locale.ROOT));
    }

    @ParameterizedTest(name = "valueToLiteral keeps the integral Number {0} exact")
    @MethodSource("integralNumbers")
    void valueToLiteralKeepsEachIntegralNumberTypeExactAlsoBeyond2Pow53(Object value, BigInteger expected) {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        Value<?> literal = coercing.valueToLiteral(value, CONTEXT, Locale.ROOT);

        assertTrue(literal instanceof IntValue);
        assertEquals(expected, ((IntValue) literal).getValue());
    }

    @Test
    void valueToLiteralKeepsALongAccumulatorExactAndTheFloatingTypesOnTheDoublePath() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);
        LongAccumulator accumulator = new LongAccumulator(Long::sum, 0L);
        accumulator.accumulate(Long.MAX_VALUE);
        DoubleAdder doubles = new DoubleAdder();
        doubles.add(1.5d);

        assertEquals(BigInteger.valueOf(Long.MAX_VALUE),
                ((IntValue) coercing.valueToLiteral(accumulator, CONTEXT, Locale.ROOT)).getValue());
        assertDecimal(new BigDecimal("1.5"), ((FloatValue) coercing.valueToLiteral(doubles, CONTEXT, Locale.ROOT)).getValue());
        assertDecimal(new BigDecimal("2.5"), ((FloatValue) coercing.valueToLiteral(2.5d, CONTEXT, Locale.ROOT)).getValue());
        assertDecimal(new BigDecimal("1.25"), ((FloatValue) coercing.valueToLiteral(new BigDecimal("1.25"), CONTEXT, Locale.ROOT)).getValue());
    }

    @Test
    void valueToLiteralWritesAnUnknownNumberExactlyThroughItsDecimalTextOrRefusesIt() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        Value<?> literal = coercing.valueToLiteral(new Fraction("12345678901234567890.5"), CONTEXT, Locale.ROOT);

        assertTrue(literal instanceof FloatValue);
        assertDecimal(new BigDecimal("12345678901234567890.5"), ((FloatValue) literal).getValue());
        assertThrows(CoercingParseValueException.class,
                () -> coercing.valueToLiteral(new Fraction("one half"), CONTEXT, Locale.ROOT));
    }

    @Test
    void aConcurrentFloatingNumberThatIsNotFiniteIsRefusedOnEveryPath() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);
        DoubleAdder adder = new DoubleAdder();
        adder.add(Double.POSITIVE_INFINITY);

        assertThrows(CoercingSerializeException.class,
                () -> coercing.serialize(map("a", list(adder)), CONTEXT, Locale.ROOT));
        assertThrows(CoercingParseValueException.class,
                () -> coercing.parseValue(map("a", list(adder)), CONTEXT, Locale.ROOT));
    }

    @ParameterizedTest(name = "a decimal out of range ({0}) is refused when a value becomes a literal")
    @MethodSource("decimalsOutOfRange")
    void aDecimalOutOfRangeIsRefusedWhenAValueBecomesALiteral(Object value) {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        assertThrows(CoercingParseValueException.class, () -> coercing.valueToLiteral(value, CONTEXT, Locale.ROOT));
    }

    @Test
    void aDecimalOutOfRangeBehindAVariableReferenceInALiteralIsRefused() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);
        ObjectValue literal = ObjectValue.newObjectValue()
                .objectField(ObjectField.newObjectField().name("amount").value(new VariableReference("v")).build()).build();

        assertThrows(CoercingParseLiteralException.class, () -> coercing.parseLiteral(literal,
                CoercedVariables.of(map("v", new BigDecimal("1e-10000"))), CONTEXT, Locale.ROOT));
    }

    @Test
    void aContainerThatContainsItselfIsAnErrorNotAStackOverflow() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);
        List<Object> cycle = cyclicList();

        assertThrows(CoercingSerializeException.class, () -> coercing.serialize(cycle, CONTEXT, Locale.ROOT));
        assertThrows(CoercingParseValueException.class, () -> coercing.parseValue(cycle, CONTEXT, Locale.ROOT));
    }

    @ParameterizedTest(name = "a cyclic {0} is a coercion error through all four methods, a variable reference included")
    @MethodSource("cyclicContainers")
    void aCyclicContainerIsACoercionErrorThroughAllFourMethodsAVariableReferenceIncluded(String kind, Supplier<Object> factory) {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);
        Object cycle = factory.get();

        assertThrows(CoercingSerializeException.class, () -> coercing.serialize(cycle, CONTEXT, Locale.ROOT));
        assertThrows(CoercingParseValueException.class, () -> coercing.parseValue(cycle, CONTEXT, Locale.ROOT));
        assertThrows(CoercingParseValueException.class, () -> coercing.valueToLiteral(cycle, CONTEXT, Locale.ROOT));
        assertThrows(CoercingParseLiteralException.class, () -> coercing.parseLiteral(
                new VariableReference("v"), CoercedVariables.of(map("v", cycle)), CONTEXT, Locale.ROOT));

        ObjectValue nested = ObjectValue.newObjectValue()
                .objectField(ObjectField.newObjectField().name("a").value(new VariableReference("v")).build()).build();
        assertThrows(CoercingParseLiteralException.class, () -> coercing.parseLiteral(
                nested, CoercedVariables.of(map("v", cycle)), CONTEXT, Locale.ROOT));
    }

    @Test
    void anOrdinaryNestedValuePassesThroughAVariableReference() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);
        Map<String, Object> value = map("a", list(1, map("b", "c")), "d", null);

        assertEquals(value, coercing.parseLiteral(new VariableReference("v"), CoercedVariables.of(map("v", value)), CONTEXT, Locale.ROOT));
    }

    @Test
    void anUnknownNumberOutsideTheRangeOfADoubleKeepsItsExactDecimalText() {
        JsonCoercing coercing = new JsonCoercing("JSON", () -> null);

        Value<?> literal = coercing.valueToLiteral(new Fraction("1e10000"), CONTEXT, Locale.ROOT);

        assertDecimal(new BigDecimal("1e10000"), ((FloatValue) literal).getValue());
    }

}
