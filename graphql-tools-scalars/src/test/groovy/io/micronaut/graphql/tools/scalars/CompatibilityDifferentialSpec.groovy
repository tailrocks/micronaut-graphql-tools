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
package io.micronaut.graphql.tools.scalars

import com.tailrocks.graphql.datetime.DateScalar
import com.tailrocks.graphql.datetime.DurationScalar
import com.tailrocks.graphql.datetime.LocalDateScalar
import com.tailrocks.graphql.datetime.LocalDateTimeScalar
import com.tailrocks.graphql.datetime.LocalTimeScalar
import com.tailrocks.graphql.datetime.OffsetDateTimeScalar
import com.tailrocks.graphql.datetime.YearMonthScalar
import graphql.language.ArrayValue
import graphql.language.BooleanValue
import graphql.language.EnumValue
import graphql.language.FloatValue
import graphql.language.IntValue
import graphql.language.NullValue
import graphql.language.ObjectValue
import graphql.language.StringValue
import graphql.schema.Coercing
import io.micronaut.graphql.tools.scalars.internal.time.TimeScalars
import io.micronaut.graphql.tools.scalars.internal.time.WireProfile
import spock.lang.Specification

import java.sql.Timestamp
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * The compatibility wire against its oracle: graphql-java-datetime 6.0.0. For every scalar that the library has, a corpus of valid,
 * lenient and invalid inputs runs through both coercions, for serialize, parseValue and parseLiteral, and the outcomes must be equal:
 * the same value, or the same exception class. The message of an exception is not compared. The two documented bugs of the oracle are
 * the intentional differences, and each is asserted on its own.
 */
class CompatibilityDifferentialSpec extends Specification {

    static final WireProfile PROFILE = new WireProfile(true, false, null)

    /** Texts that a date and time scalar reads, leniently or not at all. */
    static final List<String> DATE_TIME_TEXTS = [
            '2017-07-09T11:54:42Z', '2017-07-09T11:54:42.1Z', '2017-07-09T11:54:42.12Z', '2017-07-09T11:54:42.123Z',
            '2017-07-09T11:54:42.123456Z', '2017-07-09T11:54:42.123456789Z', '2017-07-09T11:54:42.1234567891Z',
            '2017-07-09T11:54:42+02:00', '2017-07-09T11:54:42-05:30', '2017-07-09T11:54:42+0200', '2017-07-09T11:54:42+02',
            '2017-07-09T11:54:42+18:00', '2017-07-09T11:54:42+19:00', '2017-07-09T23:30:00-05:00', '2017-07-09T01:30:00+05:00',
            '2017-07-09T11:54:42', '2017-07-09T11:54:42.5', '2017-07-09T11:54:42.123456789', '2017-07-09T11:54', '2017-07-09T11:54Z',
            '2017-07-09T24:00:00Z', '2017-07-09T23:59:60Z', '2017-07-09T23:59:59Z', '2017-07-09T00:00:00Z',
            '2017-07-09', '2017-7-9', '20170709', '2017-13-01', '2017-02-29', '2017-02-30', '2016-02-29', '2016-02-29T12:00:00Z',
            '2017-07-09t11:54:42z', '2017-07-09T11:54:42z', '2017-07-09 11:54:42', '2017-07-09T11:54:42Z ', ' 2017-07-09T11:54:42Z',
            '2017-07-09T11:54:42[Europe/Paris]', '2017-07-09T11:54:42+02:00[Europe/Paris]', '2017-07-09T11:54:42Z[UTC]',
            '', ' ', 'tomorrow', 'null', '+12345-01-01', '+12345-01-01T00:00:00Z', '-0001-01-01', '-0001-01-01T00:00:00Z',
            '0000-01-01T00:00:00Z', '9999-12-31T23:59:59.999999999Z', '+10000-01-01T00:00:00Z',
            '١٢٣٤-٠١-٠١', '2017-07-09T11:54:42Z\n', '2017-03-26T02:30:00', '2017-03-26T02:30:00Z', '2017-10-29T02:30:00Z',
            '2017-10-29T01:30:00Z', '2017-03-26'
    ]

    /** Values that are not a string and not the type of any scalar. */
    static final List<Object> OTHER_INPUTS = [
            1499601282000L, 42, 1.5d, true, null, new Object(), [], [a: 1], Instant.EPOCH, new char[0], 'x'.bytes
    ]

    static final List<Object> LITERALS = [
            IntValue.of(5), FloatValue.of(1.5d), BooleanValue.of(true), NullValue.of(), new EnumValue('X'), new ArrayValue([]),
            new ObjectValue([]), '2017-07-09', 5, null
    ]

    static final List<String> LOCAL_TIME_TEXTS = [
            '10:15', '10:15:30', '10:15:30.5', '10:15:30.123456789', '10:15:30.1234567891', '00:00', '23:59:59.999999999', '24:00',
            '24:00:00', '10:15:30Z', '10:15:30+01:00', '1:15', '10:5', '10:15:60', '10.15', '10:15:30 ', '', 'noon',
            '2017-07-09T10:15:30', 'T10:15:30', '10:15:30,5'
    ]

    static final List<String> OFFSET_DATE_TIME_TEXTS = [
            '2017-07-09T11:54:42Z', '2017-07-09T11:54:42z', '2017-07-09T11:54:42+02:00', '2017-07-09T11:54:42-05:30',
            '2017-07-09T11:54:42.123456789+01:00', '2017-07-09T11:54:42.1234567891+01:00', '2017-07-09T11:54+01:00',
            '2017-07-09T11:54:42', '2017-07-09T11:54:42+0200', '2017-07-09T11:54:42+02', '2017-07-09T11:54:42[Europe/Paris]',
            '2017-07-09T11:54:42+02:00[Europe/Paris]', '2017-07-09T11:54:42+18:00', '2017-07-09T11:54:42+19:00', '2017-07-09',
            '2017-07-09T11:54:42Z ', '', 'noon', '+12345-01-01T00:00:00Z', '2017-07-09T24:00:00Z', '2017-07-09T11:54:42+02:00:30',
            '2017-07-09T11:54:42+02:30:15'
    ]

    static final List<String> YEAR_MONTH_TEXTS = [
            '2017-07', '2017-7', '2017-07-09', '2017-07-09T11:54:42Z', 'foo 2020-03 bar', '2020-13', '2020-00', '2020-1', '2020-12',
            '0001-01', '1-1', '99-12', '2020/07', '202007', '2020-', '-07', '', 'March', ' 2020-03', '2020-03 ', '2020-3-', '+2020-03',
            '-2020-03', '2017-07-09-10', '2020-03-', 'x2020-03', '2020-03x', '2020--03', '2020-0', '2020-00-01', '2020-13-01 2021-01',
            '٢٠٢٠-٠٣', '2020-03\n', '2020-03\n2021-04'
    ]

    static final List<String> DURATION_TEXTS = [
            'PT1H30M', 'P1DT3H', '-PT1H', 'pt1h', 'PT27H', 'PT1.5S', 'PT0S', 'P1D', 'P0D', 'PT-1H', '-PT-1H30M', '+PT1H', 'PT1H30M5.123456789S',
            'PT1H30M5.1234567891S', 'P1W', 'P3Y6M4DT12H30M5S', 'P1Y', 'P1M', 'PT', 'P', '1DT3H', '90 minutes', '', 'PT1H ', ' PT1H',
            'P-1D', 'PT1,5S', 'P1DT', 'PT1H1H', 'PT99999999999999H', 'PT2562047788015215H30M7S', 'PT9223372036854775807S',
            'PT9223372036854775808S'
    ]

    static final List<Object> DATES = [
            new Date(1499601282123L), new Date(0L), new Date(-1L), new Date(1499601282000L), new Date(Long.MAX_VALUE), new Date(Long.MIN_VALUE),
            new Date(253402300799999L), new Date(253402300800000L), new Date(-62167219200000L), new Date(-62167219200001L),
            Timestamp.from(Instant.parse('2017-07-09T11:54:42.123456789Z')), Timestamp.valueOf('2017-07-09 11:54:42.5')
    ]

    static final List<LocalDateTime> LOCAL_DATE_TIMES = [
            LocalDateTime.of(2017, 7, 9, 11, 54, 42), LocalDateTime.of(2017, 7, 9, 11, 54, 42, 120_000_000),
            LocalDateTime.of(2017, 7, 9, 11, 54, 42, 123_456_000), LocalDateTime.of(2017, 7, 9, 11, 54, 42, 123_456_789),
            LocalDateTime.of(2017, 7, 9, 11, 54, 42, 1), LocalDateTime.of(2017, 7, 9, 11, 54), LocalDateTime.of(2017, 7, 9, 0, 0),
            LocalDateTime.of(2017, 7, 9, 23, 59, 59, 999_999_999), LocalDateTime.of(2017, 3, 26, 2, 30), LocalDateTime.of(2017, 3, 26, 3, 30),
            LocalDateTime.of(2017, 10, 29, 2, 30), LocalDateTime.of(2017, 10, 29, 1, 30), LocalDateTime.of(0, 1, 1, 0, 0),
            LocalDateTime.of(-1, 12, 31, 23, 59, 59), LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_999),
            LocalDateTime.of(10000, 1, 1, 0, 0), LocalDateTime.of(12345, 6, 7, 8, 9, 10), LocalDateTime.of(1900, 1, 1, 0, 0),
            LocalDateTime.of(1969, 12, 31, 23, 59, 59, 500_000_000), LocalDateTime.of(1970, 1, 1, 0, 0), LocalDateTime.of(2038, 1, 19, 3, 14, 8)
    ]

    static final List<LocalDate> LOCAL_DATES = [
            LocalDate.of(2017, 7, 9), LocalDate.of(2016, 2, 29), LocalDate.of(0, 1, 1), LocalDate.of(-1, 12, 31), LocalDate.of(9999, 12, 31),
            LocalDate.of(10000, 1, 1), LocalDate.of(12345, 6, 7), LocalDate.of(1900, 1, 1), LocalDate.MAX, LocalDate.MIN
    ]

    /**
     * The zone conversions that the comparison runs: the flag, the zone that the library is configured with, the default zone of the JVM
     * for the oracle, which has no other zone, and the default zone of the JVM for the library, which a configured zone must not depend on.
     */
    static final List<List> ZONES = [
            [false, null, 'UTC', 'UTC'], [false, null, 'Asia/Tokyo', 'Asia/Tokyo'], [false, 'Europe/Paris', 'UTC', 'Asia/Tokyo'],
            [true, 'Europe/Paris', 'Europe/Paris', 'Asia/Tokyo'], [true, '-05:00', '-05:00', 'Europe/Paris'],
            [true, 'Asia/Kolkata', 'Asia/Kolkata', 'UTC'], [true, 'America/Sao_Paulo', 'America/Sao_Paulo', 'Asia/Tokyo'],
            [true, '+14:00', '+14:00', 'UTC'], [true, 'UTC', 'UTC', 'Asia/Tokyo'],
            [true, null, 'America/New_York', 'America/New_York'], [true, null, 'Asia/Kolkata', 'Asia/Kolkata']
    ]

    TimeZone defaultZone = TimeZone.getDefault()

    void cleanup() {
        TimeZone.setDefault(defaultZone)
    }

    private static Map outcome(Closure<?> call, String jvmZone = null) {
        TimeZone before = TimeZone.getDefault()
        try {
            if (jvmZone != null) {
                TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of(jvmZone)))
            }
            [value: call.call()]
        } catch (Exception e) {
            [error: e.getClass().name]
        } finally {
            TimeZone.setDefault(before)
        }
    }

    /** Runs the same inputs through the library and the oracle, and describes every input on which they differ. */
    private static List<String> differences(Coercing ours, Coercing oracle, Collection<?> values, Collection<?> literals, Collection<?> typed,
                                            String oracleZone = null, String libraryZone = null) {
        List<String> found = []
        values.each { input ->
            def expected = outcome({ oracle.parseValue(input) }, oracleZone)
            def actual = outcome({ ours.parseValue(input) }, libraryZone)
            if (expected != actual) {
                found << "parseValue(${describe(input)}): oracle ${expected}, library ${actual}".toString()
            }
        }
        literals.each { literal ->
            def expected = outcome({ oracle.parseLiteral(literal) }, oracleZone)
            def actual = outcome({ ours.parseLiteral(literal) }, libraryZone)
            if (expected != actual) {
                found << "parseLiteral(${describe(literal)}): oracle ${expected}, library ${actual}".toString()
            }
        }
        (values + typed).each { input ->
            def expected = outcome({ oracle.serialize(input) }, oracleZone)
            def actual = outcome({ ours.serialize(input) }, libraryZone)
            if (expected != actual) {
                found << "serialize(${describe(input)}): oracle ${expected}, library ${actual}".toString()
            }
        }
        found
    }

    private static void same(Coercing ours, Coercing oracle, Collection<?> values, Collection<?> literals, Collection<?> typed,
                             String oracleZone = null, String libraryZone = null) {
        List<String> found = differences(ours, oracle, values, literals, typed, oracleZone, libraryZone)
        if (!found.isEmpty()) {
            throw new AssertionError("${found.size()} differences from the oracle:\n" + found.take(25).join('\n'))
        }
    }

    private static String describe(Object value) {
        value == null ? 'null' : "${value.getClass().simpleName} ${value.toString().replace('\n', '\\n')}"
    }

    private static List<Object> literalsOf(Collection<String> texts) {
        texts.collect { StringValue.of(it) } + LITERALS
    }

    private static Coercing ours(StandardScalar scalar, WireProfile profile = PROFILE, String format = null) {
        TimeScalars.coercing(scalar, scalar.defaultName, format, profile)
    }

    private static WireProfile profile(boolean conversion, String zone) {
        new WireProfile(true, conversion, zone == null ? null : ZoneId.of(zone))
    }

    void "LocalDateTime: the library in compatibility mode equals graphql-java-datetime, conversion #conversion, zone #zone, JVM zones #oracleZone and #libraryZone"() {
        given:
        def oracle = LocalDateTimeScalar.create('LocalDateTime', conversion, null).coercing
        def library = ours(StandardScalar.LOCAL_DATE_TIME, profile(conversion, zone))
        def typed = conversion ? LOCAL_DATE_TIMES.findAll { it.year > -9999 && it.year < 9999 } : LOCAL_DATE_TIMES + [LocalDateTime.MAX, LocalDateTime.MIN]

        expect:
        same(library, oracle, DATE_TIME_TEXTS + OTHER_INPUTS, literalsOf(DATE_TIME_TEXTS), typed + LOCAL_DATES + DATES, oracleZone, libraryZone)

        where:
        [conversion, zone, oracleZone, libraryZone] << ZONES
    }

    void "LocalDate: the library in compatibility mode equals graphql-java-datetime, conversion #conversion, zone #zone, JVM zones #oracleZone and #libraryZone"() {
        given:
        def oracle = LocalDateScalar.create('LocalDate', conversion, null).coercing
        def library = ours(StandardScalar.LOCAL_DATE, profile(conversion, zone))

        expect:
        same(library, oracle, DATE_TIME_TEXTS + OTHER_INPUTS, literalsOf(DATE_TIME_TEXTS), LOCAL_DATES + LOCAL_DATE_TIMES + DATES, oracleZone, libraryZone)

        where:
        [conversion, zone, oracleZone, libraryZone] << ZONES
    }

    /** A pattern with {@code yyyy}, the year of the era in the oracle and the proleptic year here, differs for the years up to 0 only. */
    static final List<String> POSITIVE_YEARS = DATE_TIME_TEXTS.findAll { !it.startsWith('-') && !it.startsWith('0000') }

    void "LocalDateTime with the pattern #pattern: the library tries it first and then reads as graphql-java-datetime does"() {
        given:
        def oracle = LocalDateTimeScalar.create('LocalDateTime', conversion, DateTimeFormatter.ofPattern(pattern)).coercing
        def library = ours(StandardScalar.LOCAL_DATE_TIME, profile(conversion, 'Europe/Paris'), pattern)
        TimeZone.setDefault(TimeZone.getTimeZone('Europe/Paris'))

        expect:
        same(library, oracle, POSITIVE_YEARS + inputs, literalsOf(POSITIVE_YEARS + inputs), LOCAL_DATE_TIMES.findAll { it.year > 0 && it.year < 9999 })

        where:
        pattern                       | conversion | inputs
        "yyyy-MM-dd'T'HH:mm:ss"       | false      | ['2020-07-06T01:02:03', '2020-07-06T01:02:03.5Z', '2020-07-06T01:02']
        "yyyy-MM-dd'T'HH:mm:ss"       | true       | ['2020-07-06T01:02:03', '2020-07-06T01:02:03.5Z']
        "yyyy/MM/dd HH:mm"            | false      | ['2020/07/06 01:02', '2020/07/06 01:02:03', '2020-07-06']
        "dd.MM.yyyy HH:mm:ss"         | true       | ['06.07.2020 01:02:03', '06.07.2020']
    }

    void "LocalDate with the pattern #pattern: the library tries it first and then reads as graphql-java-datetime does"() {
        given:
        def oracle = LocalDateScalar.create('LocalDate', conversion, DateTimeFormatter.ofPattern(pattern)).coercing
        def library = ours(StandardScalar.LOCAL_DATE, profile(conversion, 'Europe/Paris'), pattern)
        TimeZone.setDefault(TimeZone.getTimeZone('Europe/Paris'))

        expect:
        same(library, oracle, POSITIVE_YEARS + inputs, literalsOf(POSITIVE_YEARS + inputs), LOCAL_DATES.findAll { it.year > 0 && it.year < 9999 })

        where:
        pattern        | conversion | inputs
        'MM/dd/yyyy'   | false      | ['02/09/1993', '1993-02-09', '12/31/1999', '13/01/2000']
        'dd.MM.yyyy'   | true       | ['09.02.1993', '1993-02-09T23:30:00Z']
        'yyyyMMdd'     | false      | ['19930209', '1993-02-09']
    }

    void "LocalTime: the library equals graphql-java-datetime"() {
        given:
        def oracle = LocalTimeScalar.create('LocalTime').coercing
        def typed = [LocalTime.of(10, 15), LocalTime.of(10, 15, 30), LocalTime.of(10, 15, 30, 500_000_000), LocalTime.of(10, 15, 30, 123_456_789),
                     LocalTime.MIDNIGHT, LocalTime.MAX, LocalTime.NOON, LocalTime.of(0, 0, 0, 1_000_000)]

        expect:
        same(ours(StandardScalar.LOCAL_TIME), oracle, LOCAL_TIME_TEXTS + OTHER_INPUTS, literalsOf(LOCAL_TIME_TEXTS), typed)
    }

    void "OffsetDateTime: the library equals graphql-java-datetime"() {
        given:
        def oracle = OffsetDateTimeScalar.create('OffsetDateTime').coercing
        def typed = [OffsetDateTime.of(2017, 7, 9, 11, 54, 42, 0, ZoneOffset.UTC), OffsetDateTime.of(2017, 7, 9, 11, 54, 42, 0, ZoneOffset.ofHours(2)),
                     OffsetDateTime.of(2017, 7, 9, 11, 54, 42, 120_000_000, ZoneOffset.ofHoursMinutes(-5, -30)),
                     OffsetDateTime.of(2017, 7, 9, 11, 54, 42, 123_456_789, ZoneOffset.ofTotalSeconds(3661)),
                     OffsetDateTime.of(2017, 7, 9, 11, 54, 0, 0, ZoneOffset.ofHours(18)), OffsetDateTime.of(12345, 7, 9, 0, 0, 0, 0, ZoneOffset.UTC),
                     OffsetDateTime.MAX, OffsetDateTime.MIN]

        expect:
        same(ours(StandardScalar.OFFSET_DATE_TIME), oracle, OFFSET_DATE_TIME_TEXTS + OTHER_INPUTS, literalsOf(OFFSET_DATE_TIME_TEXTS), typed)
    }

    void "YearMonth: the library equals graphql-java-datetime on every input but the ones that cut a number out of a longer one"() {
        given:
        def oracle = YearMonthScalar.create('YearMonth').coercing
        def typed = [YearMonth.of(2017, 7), YearMonth.of(1, 1), YearMonth.of(0, 12), YearMonth.of(-1, 1), YearMonth.of(9999, 12),
                     YearMonth.of(10000, 1), YearMonth.of(12345, 1), YearMonth.of(-12345, 12)]
        def cut = ['12345-01', '12345-01-01', '99999-12', '2020-123', '2020-1234', '1234567-08', 'x12345-06']
        def texts = YEAR_MONTH_TEXTS - cut

        expect:
        same(ours(StandardScalar.YEAR_MONTH), oracle, texts + OTHER_INPUTS, literalsOf(texts), typed.findAll { it.year >= 0 && it.year <= 9999 })
    }

    void "YearMonth: a year or a month cut out of a longer run of digits is invalid here, and read as the last digits by the oracle: #text"() {
        given:
        def oracle = YearMonthScalar.create('YearMonth').coercing
        def library = ours(StandardScalar.YEAR_MONTH)

        expect: 'the oracle truncates'
        oracle.parseValue(text) == truncated

        and: 'the library rejects, as a value and as a literal'
        outcome { library.parseValue(text) } == [error: 'graphql.schema.CoercingParseValueException']
        outcome { library.parseLiteral(StringValue.of(text)) } == [error: 'graphql.schema.CoercingParseLiteralException']
        outcome { library.serialize(text) } == [error: 'graphql.schema.CoercingSerializeException']

        where:
        text           | truncated
        '12345-01'     | YearMonth.of(2345, 1)
        '12345-01-01'  | YearMonth.of(2345, 1)
        '99999-12'     | YearMonth.of(9999, 12)
        '2020-123'     | YearMonth.of(2020, 12)
        '2020-1234'    | YearMonth.of(2020, 12)
        'x12345-06'    | YearMonth.of(2345, 6)
        '2017-0709'    | YearMonth.of(2017, 7)
        '20170-01'     | YearMonth.of(170, 1)
    }

    void "YearMonth: the writes of a year of five digits are the same"() {
        given:
        def oracle = YearMonthScalar.create('YearMonth').coercing

        expect:
        ours(StandardScalar.YEAR_MONTH).serialize(YearMonth.of(12345, 1)) == oracle.serialize(YearMonth.of(12345, 1))
        ours(StandardScalar.YEAR_MONTH).serialize(YearMonth.of(12345, 1)) == '12345-01'
    }

    void "Duration: the library equals graphql-java-datetime, and neither reads years or months"() {
        given:
        def oracle = DurationScalar.create('Duration').coercing
        def typed = [Duration.ZERO, Duration.ofSeconds(1), Duration.ofMillis(1500), Duration.ofHours(27), Duration.ofDays(1).plusHours(3),
                     Duration.ofSeconds(-1), Duration.ofNanos(1), Duration.ofSeconds(Long.MAX_VALUE), Duration.ofSeconds(Long.MIN_VALUE, 0),
                     Duration.ofSeconds(-1, 500_000_000)]

        expect:
        same(ours(StandardScalar.DURATION), oracle, DURATION_TEXTS + OTHER_INPUTS, literalsOf(DURATION_TEXTS), typed)
        outcome { oracle.parseValue('P3Y6M4DT12H30M5S') } == [error: 'graphql.schema.CoercingParseValueException']
        outcome { ours(StandardScalar.DURATION).parseValue('P3Y6M4DT12H30M5S') } == [error: 'graphql.schema.CoercingParseValueException']
    }

    void "Date: the library equals graphql-java-datetime"() {
        given:
        def oracle = DateScalar.create('Date').coercing
        def texts = DATE_TIME_TEXTS + ['2017-07-09T11:54:42.123Z', '1970-01-01T00:00:00Z', '1969-12-31T23:59:59.999Z', '2017-07-09T11:54:42.123456789Z']

        expect:
        same(ours(StandardScalar.DATE), oracle, texts + OTHER_INPUTS, literalsOf(texts), DATES + LOCAL_DATE_TIMES + LOCAL_DATES)
    }

    void "#scalar #operation of #input: graphql-java-datetime leaks #leaked, the library throws the exception of the coercion"() {
        given:
        def oracleCoercing = oracle.call()
        def library = ours(scalarOf, profile(conversion, 'Asia/Tokyo'))
        def call = { Coercing c ->
            switch (operation) {
                case 'serialize': return { c.serialize(input) }
                case 'parseValue': return { c.parseValue(input) }
                default: return { c.parseLiteral(StringValue.of(input)) }
            }
        }

        expect:
        outcome(call(oracleCoercing), conversion ? 'Asia/Tokyo' : null) == [error: leaked]
        outcome(call(library), conversion ? 'Asia/Tokyo' : null) == [error: expected]

        where:
        scalar          | scalarOf                    | oracle                                                              | conversion | operation      | input                              | leaked                                     | expected
        'Date'          | StandardScalar.DATE         | { DateScalar.create('Date').coercing }                              | false      | 'parseValue'   | '+999999999-12-31T23:59:59Z'       | 'java.lang.IllegalArgumentException'       | 'graphql.schema.CoercingParseValueException'
        'Date'          | StandardScalar.DATE         | { DateScalar.create('Date').coercing }                              | false      | 'parseLiteral' | '+999999999-12-31T23:59:59Z'       | 'java.lang.IllegalArgumentException'       | 'graphql.schema.CoercingParseLiteralException'
        'Date'          | StandardScalar.DATE         | { DateScalar.create('Date').coercing }                              | false      | 'serialize'    | new java.sql.Date(0)               | 'java.lang.UnsupportedOperationException'  | 'graphql.schema.CoercingSerializeException'
        'LocalDateTime' | StandardScalar.LOCAL_DATE_TIME | { LocalDateTimeScalar.create('LocalDateTime', true, null).coercing } | true       | 'serialize'    | LocalDateTime.MIN                  | 'java.time.DateTimeException'              | 'graphql.schema.CoercingSerializeException'
        'LocalDateTime' | StandardScalar.LOCAL_DATE_TIME | { LocalDateTimeScalar.create('LocalDateTime', true, null).coercing } | true       | 'parseValue'   | '+999999999-12-31T23:59:59Z'       | 'java.time.DateTimeException'              | 'graphql.schema.CoercingParseValueException'
        'LocalDateTime' | StandardScalar.LOCAL_DATE_TIME | { LocalDateTimeScalar.create('LocalDateTime', true, null).coercing } | true       | 'parseLiteral' | '+999999999-12-31T23:59:59Z'       | 'java.time.DateTimeException'              | 'graphql.schema.CoercingParseLiteralException'
    }

    void "the corpus is not trivial: the oracle accepts and rejects a good share of each"() {
        given:
        def oracle = LocalDateTimeScalar.create('LocalDateTime', false, null).coercing
        def accepted = DATE_TIME_TEXTS.count { text -> !outcome { oracle.parseValue(text) }.containsKey('error') }

        expect:
        accepted > 15
        DATE_TIME_TEXTS.size() - accepted > 15
    }

}
