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
import graphql.language.IntValue;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import io.micronaut.graphql.tools.scalars.internal.time.TimeScalars;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Period;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A table of values for each java.time scalar, with the default format and with a configured one. */
class JavaTimeScalarsTest {

    static final GraphQLContext CONTEXT = GraphQLContext.getDefault();
    static final Instant INSTANT = Instant.parse("2026-12-24T10:15:30Z");

    static Stream<Arguments> roundTrips() {
        return Stream.of(
                Arguments.of(StandardScalar.INSTANT, "iso", Instant.parse("2026-12-24T10:15:30.250Z"), "2026-12-24T10:15:30.250Z"),
                Arguments.of(StandardScalar.INSTANT, "epoch-seconds", Instant.ofEpochSecond(1_700_000_000L), 1_700_000_000L),
                Arguments.of(StandardScalar.INSTANT, "epoch-millis", Instant.ofEpochMilli(1_700_000_000_123L), 1_700_000_000_123L),
                Arguments.of(StandardScalar.INSTANT, "yyyy-MM-dd HH:mm:ss", INSTANT, "2026-12-24 10:15:30"),
                Arguments.of(StandardScalar.LOCAL_DATE, "dd/MM/yyyy", LocalDate.of(2026, 12, 24), "24/12/2026"),
                Arguments.of(StandardScalar.LOCAL_DATE, "yyyyMMdd", LocalDate.of(2026, 1, 2), "20260102"),
                Arguments.of(StandardScalar.LOCAL_TIME, null, LocalTime.of(10, 15, 30), "10:15:30"),
                Arguments.of(StandardScalar.LOCAL_TIME, "HH.mm", LocalTime.of(10, 15), "10.15"),
                Arguments.of(StandardScalar.LOCAL_DATE_TIME, null, LocalDateTime.of(2026, 12, 24, 10, 15, 30), "2026-12-24T10:15:30"),
                Arguments.of(StandardScalar.LOCAL_DATE_TIME, "yyyy-MM-dd HH:mm:ss", LocalDateTime.of(2026, 12, 24, 10, 15, 30), "2026-12-24 10:15:30"),
                Arguments.of(StandardScalar.OFFSET_TIME, null, OffsetTime.of(10, 15, 30, 0, ZoneOffset.ofHours(1)), "10:15:30+01:00"),
                Arguments.of(StandardScalar.OFFSET_TIME, "HH:mm XXX", OffsetTime.of(10, 15, 0, 0, ZoneOffset.ofHours(1)), "10:15 +01:00"),
                Arguments.of(StandardScalar.OFFSET_DATE_TIME, null, OffsetDateTime.of(2026, 12, 24, 10, 15, 30, 0, ZoneOffset.ofHours(1)), "2026-12-24T10:15:30+01:00"),
                Arguments.of(StandardScalar.OFFSET_DATE_TIME, "yyyy-MM-dd HH:mm:ssXXX", OffsetDateTime.of(2026, 12, 24, 10, 15, 30, 0, ZoneOffset.UTC), "2026-12-24 10:15:30Z"),
                Arguments.of(StandardScalar.ZONED_DATE_TIME, null, ZonedDateTime.of(2026, 12, 24, 10, 15, 30, 0, ZoneId.of("Europe/Paris")), "2026-12-24T10:15:30+01:00[Europe/Paris]"),
                Arguments.of(StandardScalar.ZONED_DATE_TIME, "yyyy-MM-dd HH:mm VV", ZonedDateTime.of(2026, 12, 24, 10, 15, 0, 0, ZoneId.of("Europe/Paris")), "2026-12-24 10:15 Europe/Paris"),
                Arguments.of(StandardScalar.YEAR_MONTH, null, YearMonth.of(2026, 12), "2026-12"),
                Arguments.of(StandardScalar.YEAR_MONTH, "MM/yyyy", YearMonth.of(2026, 12), "12/2026"),
                Arguments.of(StandardScalar.YEAR, null, Year.of(2026), "2026"),
                Arguments.of(StandardScalar.YEAR, "yyyy", Year.of(2026), "2026"),
                Arguments.of(StandardScalar.DURATION, null, Duration.ofMinutes(90), "PT1H30M"),
                Arguments.of(StandardScalar.DURATION, "seconds", Duration.ofSeconds(90), 90L),
                Arguments.of(StandardScalar.DURATION, "millis", Duration.ofMillis(1500), 1500L),
                Arguments.of(StandardScalar.PERIOD, null, Period.of(1, 2, 3), "P1Y2M3D")
        );
    }

    static Stream<Arguments> rejectedInputs() {
        return Stream.of(
                Arguments.of(StandardScalar.LOCAL_DATE, null, "tomorrow"),
                Arguments.of(StandardScalar.LOCAL_DATE, null, "2026-13-01"),
                Arguments.of(StandardScalar.LOCAL_DATE, null, "2026-02-30"),
                Arguments.of(StandardScalar.LOCAL_DATE, null, "24/12/2026"),
                Arguments.of(StandardScalar.LOCAL_DATE, null, 20261224),
                Arguments.of(StandardScalar.LOCAL_DATE, null, ""),
                Arguments.of(StandardScalar.LOCAL_DATE, "dd/MM/yyyy", "2026-12-24"),
                Arguments.of(StandardScalar.LOCAL_DATE, "dd/MM/yyyy", "31/02/2026"),
                Arguments.of(StandardScalar.YEAR_MONTH, "MM/yyyy", "13/2026"),
                Arguments.of(StandardScalar.LOCAL_TIME, null, "25:00:00"),
                Arguments.of(StandardScalar.LOCAL_DATE_TIME, null, "2026-12-24"),
                Arguments.of(StandardScalar.OFFSET_DATE_TIME, null, "2026-12-24T10:15:30"),
                Arguments.of(StandardScalar.ZONED_DATE_TIME, null, "2026-12-24T10:15:30+01:00[Nowhere/Land]"),
                Arguments.of(StandardScalar.INSTANT, null, "2026-12-24T10:15:30+01:00x"),
                Arguments.of(StandardScalar.INSTANT, "epoch-millis", "1700000000000"),
                Arguments.of(StandardScalar.INSTANT, "epoch-millis", 1.5d),
                Arguments.of(StandardScalar.INSTANT, "epoch-seconds", Long.MAX_VALUE),
                Arguments.of(StandardScalar.YEAR_MONTH, null, "2026-1"),
                Arguments.of(StandardScalar.YEAR, null, "year"),
                Arguments.of(StandardScalar.DURATION, null, "90 minutes"),
                Arguments.of(StandardScalar.DURATION, "seconds", "PT1M"),
                Arguments.of(StandardScalar.PERIOD, null, "P1X")
        );
    }

    static Stream<String> dateTexts() {
        return Stream.of("0001-01-01", "9999-12-31", "+10000-01-01", "-0001-01-01", "2024-02-29");
    }

    static Stream<String> instantTextsOutsideTheFastPath() {
        return Stream.of("2026-13-24T10:15:30Z", "2026-02-30T10:15:30Z", "2025-02-29T10:15:30Z", "2026-12-24T24:15:30Z",
                "2026-12-24T10:60:30Z", "2026-12-24T10:15:30.1234567890Z", "2026-12-24 10:15:30Z", "2026-12-24T10:15:3xZ",
                "2026-12-24T10:15:30", "Z");
    }

    static Stream<Arguments> unsupportedFormats() {
        return Stream.of(
                Arguments.of(StandardScalar.PERIOD, "dd"),
                Arguments.of(StandardScalar.DURATION, "HH:mm"),
                Arguments.of(StandardScalar.LOCAL_DATE, "not a pattern {")
        );
    }

    static Stream<Arguments> valueToLiteralCases() {
        return Stream.of(
                Arguments.of(StandardScalar.LOCAL_DATE, null, "2026-12-24", "2026-12-24"),
                Arguments.of(StandardScalar.LOCAL_DATE, null, LocalDate.of(2026, 12, 24), "2026-12-24"),
                Arguments.of(StandardScalar.LOCAL_DATE, "dd/MM/yyyy", "24/12/2026", "24/12/2026"),
                Arguments.of(StandardScalar.INSTANT, null, "2026-12-24T10:15:30Z", "2026-12-24T10:15:30Z")
        );
    }

    static Stream<Arguments> optionalSectionPatterns() {
        return Stream.of(
                Arguments.of(StandardScalar.LOCAL_DATE, "[G ]yyyy-MM-dd", "2026-05-01", "{era} 2026-05-01", LocalDate.of(2026, 5, 1)),
                Arguments.of(StandardScalar.LOCAL_DATE, "[G ]yyyy-MM-dd", "{era} 2026-05-01", "{era} 2026-05-01", LocalDate.of(2026, 5, 1)),
                Arguments.of(StandardScalar.LOCAL_DATE, "yyyy-MM-dd[ G]", "2026-05-01", "2026-05-01 {era}", LocalDate.of(2026, 5, 1)),
                Arguments.of(StandardScalar.LOCAL_DATE_TIME, "[G ]yyyy-MM-dd HH:mm", "2026-05-01 10:15", "{era} 2026-05-01 10:15", LocalDateTime.of(2026, 5, 1, 10, 15)),
                Arguments.of(StandardScalar.OFFSET_DATE_TIME, "[G ]yyyy-MM-dd HH:mmXXX", "2026-05-01 10:15Z", "{era} 2026-05-01 10:15Z", OffsetDateTime.of(2026, 5, 1, 10, 15, 0, 0, ZoneOffset.UTC)),
                Arguments.of(StandardScalar.ZONED_DATE_TIME, "[G ]yyyy-MM-dd HH:mmXXX", "2026-05-01 10:15Z", "{era} 2026-05-01 10:15Z", ZonedDateTime.of(2026, 5, 1, 10, 15, 0, 0, ZoneOffset.UTC)),
                Arguments.of(StandardScalar.INSTANT, "[G ]yyyy-MM-dd HH:mm:ss", "2026-05-01 10:15:30", "{era} 2026-05-01 10:15:30", Instant.parse("2026-05-01T10:15:30Z")),
                Arguments.of(StandardScalar.YEAR_MONTH, "[G ]yyyy-MM", "2026-05", "{era} 2026-05", YearMonth.of(2026, 5)),
                Arguments.of(StandardScalar.YEAR, "[G ]yyyy", "2026", "{era} 2026", Year.of(2026))
        );
    }

    @ParameterizedTest(name = "{0} with the format {1} writes {3} and reads it back")
    @MethodSource("roundTrips")
    void writesTheValueAndReadsItBack(StandardScalar scalar, String format, Object value, Object wire) {
        Coercing<?, ?> coercing = TimeScalars.coercing(scalar, scalar.getDefaultName(), format);

        assertEquals(wire, coercing.serialize(value, CONTEXT, Locale.ROOT));
        assertEquals(value, coercing.parseValue(wire, CONTEXT, Locale.ROOT));
        if (wire instanceof String) {
            assertEquals(value, coercing.parseLiteral(StringValue.of((String) wire), CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT));
        } else {
            assertEquals(value, coercing.parseLiteral(new IntValue(BigInteger.valueOf((Long) wire)), CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT));
        }
    }

    @ParameterizedTest(name = "{0} with the format {1} rejects the input {2}")
    @MethodSource("rejectedInputs")
    void rejectsTheInput(StandardScalar scalar, String format, Object input) {
        Coercing<?, ?> coercing = TimeScalars.coercing(scalar, scalar.getDefaultName(), format);

        CoercingParseValueException e = assertThrows(CoercingParseValueException.class,
                () -> coercing.parseValue(input, CONTEXT, Locale.ROOT));

        assertTrue(e.getMessage().startsWith(scalar.getDefaultName() + ": "));
        assertFalse(e.getMessage().contains("java."));
    }

    @Test
    void aLiteralOfTheWrongKindAndAValueThatIsNotTheJavaTypeFailWithTheExceptionOfTheirPhase() {
        Coercing<?, ?> coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, "LocalDate", null);

        assertThrows(CoercingParseLiteralException.class,
                () -> coercing.parseLiteral(IntValue.of(5), CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT));

        CoercingSerializeException e = assertThrows(CoercingSerializeException.class,
                () -> coercing.serialize("2026-12-24", CONTEXT, Locale.ROOT));
        assertTrue(e.getMessage().startsWith("LocalDate: "));
        assertFalse(e.getMessage().contains("java."));
        assertFalse(e.getMessage().contains("String"));
    }

    @Test
    void aPatternThatCannotWriteTheJavaTypeFailsWhenAValueIsWritten() {
        Coercing<?, ?> coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, "LocalDate", "HH:mm");

        assertThrows(CoercingSerializeException.class,
                () -> coercing.serialize(LocalDate.of(2026, 12, 24), CONTEXT, Locale.ROOT));
    }

    @ParameterizedTest(name = "the date fast path agrees with the ISO parser for {0}")
    @MethodSource("dateTexts")
    void theDateFastPathAgreesWithTheIsoParserForExpandedAndUnusualYears(String text) {
        Coercing<?, ?> coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, "LocalDate", null);

        assertEquals(LocalDate.parse(text), coercing.parseValue(text, CONTEXT, Locale.ROOT));
        assertEquals(text, coercing.serialize(coercing.parseValue(text, CONTEXT, Locale.ROOT), CONTEXT, Locale.ROOT));
    }

    @Test
    void theInstantFastPathAgreesWithInstantParseForRandomInstantsFractionsAndTheEdgesOfTheCalendar() {
        Coercing<?, ?> coercing = TimeScalars.coercing(StandardScalar.INSTANT, "Instant", null);
        Random random = new Random(46);
        List<String> texts = new ArrayList<>(List.of("0000-01-01T00:00:00Z", "1970-01-01T00:00:00Z", "1969-12-31T23:59:59.999999999Z",
                "2024-02-29T12:00:00Z", "2100-02-28T23:59:59Z", "2000-02-29T00:00:00.5Z", "9999-12-31T23:59:59.123456Z",
                "2026-12-24T10:15:30.1Z"));
        for (int i = 0; i < 2000; i++) {
            Instant instant = Instant.ofEpochSecond(random.nextLong() % 253_402_300_800L, random.nextInt(1_000_000_000));
            if (instant.getEpochSecond() >= -62_167_219_200L) {
                texts.add(instant.toString());
            }
        }

        for (String text : texts) {
            assertEquals(Instant.parse(text), coercing.parseValue(text, CONTEXT, Locale.ROOT), text);
        }
    }

    @Test
    void theInstantWriterAgreesWithInstantToStringAlsoOutsideTheYearsTheFastPathWrites() {
        Coercing<?, ?> coercing = TimeScalars.coercing(StandardScalar.INSTANT, "Instant", null);
        Random random = new Random(47);
        List<Instant> instants = new ArrayList<>(List.of(Instant.EPOCH, Instant.MIN, Instant.MAX,
                Instant.parse("0000-01-01T00:00:00Z"), Instant.parse("-0001-12-31T23:59:59Z"),
                Instant.parse("9999-12-31T23:59:59.999999999Z"), Instant.parse("+10000-01-01T00:00:00Z"),
                Instant.parse("2024-02-29T00:00:00.120Z"), Instant.parse("2024-02-29T00:00:00.000120Z"),
                Instant.parse("1900-03-01T05:06:07.000000001Z")));
        for (int i = 0; i < 5000; i++) {
            instants.add(Instant.ofEpochSecond(random.nextLong() % 400_000_000_000L, random.nextInt(1_000_000_000)));
        }

        for (Instant instant : instants) {
            assertEquals(instant.toString(), coercing.serialize(instant, CONTEXT, Locale.ROOT));
        }
    }

    @ParameterizedTest(name = "a text that the instant fast path does not take, {0}, is read or refused by the JDK parser")
    @MethodSource("instantTextsOutsideTheFastPath")
    void aTextThatTheInstantFastPathDoesNotTakeIsReadOrRefusedByTheJdkParser(String text) {
        Coercing<?, ?> coercing = TimeScalars.coercing(StandardScalar.INSTANT, "Instant", null);

        assertEquals(Instant.parse("2026-12-24T09:15:30Z"), coercing.parseValue("2026-12-24T10:15:30+01:00", CONTEXT, Locale.ROOT));
        assertEquals(Instant.parse("2016-12-31T23:59:60Z"), coercing.parseValue("2016-12-31T23:59:60Z", CONTEXT, Locale.ROOT));

        assertThrows(CoercingParseValueException.class, () -> coercing.parseValue(text, CONTEXT, Locale.ROOT));
    }

    @Test
    void theOldCoercingMethodsAgreeWithTheNewOnes() {
        Coercing<?, ?> coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, "LocalDate", null);

        assertEquals("2026-12-24", coercing.serialize(LocalDate.of(2026, 12, 24)));
        assertEquals(LocalDate.of(2026, 12, 24), coercing.parseValue("2026-12-24"));
        assertEquals(LocalDate.of(2026, 12, 24), coercing.parseLiteral(StringValue.of("2026-12-24")));
        assertTrue(coercing.valueToLiteral(LocalDate.of(2026, 12, 24)) instanceof StringValue);
    }

    @ParameterizedTest(name = "{0} with the format {1} is rejected when the coercion is built")
    @MethodSource("unsupportedFormats")
    void aFormatThatAScalarDoesNotHaveIsRejectedWhenTheCoercionIsBuilt(StandardScalar scalar, String format) {
        assertThrows(IllegalArgumentException.class, () -> TimeScalars.coercing(scalar, scalar.getDefaultName(), format));
    }

    @ParameterizedTest(name = "valueToLiteral of {2} with the format {1} writes {3}")
    @MethodSource("valueToLiteralCases")
    void valueToLiteralTakesTheExternalInputOfParseValueAndWritesItInTheWireFormat(StandardScalar scalar, String format,
                                                                                    Object input, String literal) {
        Coercing<?, ?> coercing = TimeScalars.coercing(scalar, scalar.getDefaultName(), format);

        Value<?> value = coercing.valueToLiteral(input, CONTEXT, Locale.ROOT);
        assertEquals(literal, ((StringValue) value).getValue());
    }

    @Test
    void aConfiguredDatePatternIsStrictAndReadsAndWritesTheYearAsWritten() {
        Coercing<?, ?> coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, "LocalDate", "dd/MM/yyyy");

        assertEquals(LocalDate.of(2026, 12, 24), coercing.parseValue("24/12/2026", CONTEXT, Locale.ROOT));
        assertEquals("24/12/2026", coercing.serialize(LocalDate.of(2026, 12, 24), CONTEXT, Locale.ROOT));
    }

    @Test
    void anInstantWithNineFractionalDigitsIsReadLikeInstantParse() {
        Coercing<?, ?> coercing = TimeScalars.coercing(StandardScalar.INSTANT, "Instant", null);

        assertEquals(Instant.parse("2026-12-24T10:15:30.123456789Z"),
                coercing.parseValue("2026-12-24T10:15:30.123456789Z", CONTEXT, Locale.ROOT));
    }

    @Test
    void aPatternWithAnEraKeepsTheYearOfEra() {
        Coercing<?, ?> coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, "LocalDate", "G yyyy-MM-dd");

        for (LocalDate date : List.of(LocalDate.of(2026, 12, 24), LocalDate.of(0, 1, 1), LocalDate.of(-5, 3, 4))) {
            assertEquals(date, coercing.parseValue(coercing.serialize(date, CONTEXT, Locale.ROOT), CONTEXT, Locale.ROOT));
        }
    }

    @ParameterizedTest(name = "{0} with the optional-section pattern {1} reads {2} and writes {3}")
    @MethodSource("optionalSectionPatterns")
    void anOptionalSectionPatternReadsAndWritesTheEraText(StandardScalar scalar, String format, String wire, String written, Object value) {
        Coercing<?, ?> coercing = TimeScalars.coercing(scalar, scalar.getDefaultName(), format);
        String era = DateTimeFormatter.ofPattern("G", Locale.ROOT).format(LocalDate.of(2026, 5, 1));

        // The era text is the one of the JDK, AD or CE.
        assertEquals(value, coercing.parseValue(wire.replace("{era}", era), CONTEXT, Locale.ROOT));
        assertEquals(value, coercing.parseValue(written.replace("{era}", era), CONTEXT, Locale.ROOT));
        assertEquals(written.replace("{era}", era), coercing.serialize(value, CONTEXT, Locale.ROOT));
    }

    @Test
    void anOptionalSectionStaysStrictSoADateThatDoesNotExistIsRefused() {
        Coercing<?, ?> coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, "LocalDate", "[G ]yyyy-MM-dd");

        assertThrows(CoercingParseValueException.class, () -> coercing.parseValue("2026-02-31", CONTEXT, Locale.ROOT));
    }

}
