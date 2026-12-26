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

import graphql.GraphQLContext
import graphql.execution.CoercedVariables
import graphql.language.IntValue
import graphql.language.StringValue
import graphql.schema.CoercingParseLiteralException
import graphql.schema.CoercingParseValueException
import graphql.schema.CoercingSerializeException
import io.micronaut.graphql.tools.scalars.internal.time.TimeScalars
import spock.lang.Specification

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.OffsetTime
import java.time.Period
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** A table of values for each java.time scalar, with the default format and with a configured one. */
class JavaTimeScalarsSpec extends Specification {

    static final GraphQLContext CONTEXT = GraphQLContext.getDefault()
    static final Instant INSTANT = Instant.parse('2026-12-24T10:15:30Z')

    void "#scalar with the format #format writes #wire and reads it back"() {
        given:
        def coercing = TimeScalars.coercing(scalar, scalar.getDefaultName(), format)

        expect:
        coercing.serialize(value, CONTEXT, Locale.ROOT) == wire
        coercing.parseValue(wire, CONTEXT, Locale.ROOT) == value
        if (wire instanceof String) {
            assert coercing.parseLiteral(StringValue.of(wire), CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT) == value
        } else {
            assert coercing.parseLiteral(new IntValue(BigInteger.valueOf((long) wire)), CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT) == value
        }

        where:
        scalar                                 | format                    | value                                                                  | wire
        StandardScalar.INSTANT                 | 'iso'                     | Instant.parse('2026-12-24T10:15:30.250Z')                              | '2026-12-24T10:15:30.250Z'
        StandardScalar.INSTANT                 | 'epoch-seconds'           | Instant.ofEpochSecond(1_700_000_000L)                                  | 1_700_000_000L
        StandardScalar.INSTANT                 | 'epoch-millis'            | Instant.ofEpochMilli(1_700_000_000_123L)                               | 1_700_000_000_123L
        StandardScalar.INSTANT                 | 'yyyy-MM-dd HH:mm:ss'     | INSTANT                                                                | '2026-12-24 10:15:30'
        StandardScalar.LOCAL_DATE              | 'dd/MM/yyyy'              | LocalDate.of(2026, 12, 24)                                             | '24/12/2026'
        StandardScalar.LOCAL_DATE              | 'yyyyMMdd'                | LocalDate.of(2026, 1, 2)                                               | '20260102'
        StandardScalar.LOCAL_TIME              | null                      | LocalTime.of(10, 15, 30)                                               | '10:15:30'
        StandardScalar.LOCAL_TIME              | 'HH.mm'                   | LocalTime.of(10, 15)                                                   | '10.15'
        StandardScalar.LOCAL_DATE_TIME         | null                      | LocalDateTime.of(2026, 12, 24, 10, 15, 30)                             | '2026-12-24T10:15:30'
        StandardScalar.LOCAL_DATE_TIME         | 'yyyy-MM-dd HH:mm:ss'     | LocalDateTime.of(2026, 12, 24, 10, 15, 30)                             | '2026-12-24 10:15:30'
        StandardScalar.OFFSET_TIME             | null                      | OffsetTime.of(10, 15, 30, 0, ZoneOffset.ofHours(1))                    | '10:15:30+01:00'
        StandardScalar.OFFSET_TIME             | 'HH:mm XXX'               | OffsetTime.of(10, 15, 0, 0, ZoneOffset.ofHours(1))                     | '10:15 +01:00'
        StandardScalar.OFFSET_DATE_TIME        | null                      | OffsetDateTime.of(2026, 12, 24, 10, 15, 30, 0, ZoneOffset.ofHours(1))  | '2026-12-24T10:15:30+01:00'
        StandardScalar.OFFSET_DATE_TIME        | 'yyyy-MM-dd HH:mm:ssXXX'  | OffsetDateTime.of(2026, 12, 24, 10, 15, 30, 0, ZoneOffset.UTC)         | '2026-12-24 10:15:30Z'
        StandardScalar.ZONED_DATE_TIME         | null                      | ZonedDateTime.of(2026, 12, 24, 10, 15, 30, 0, ZoneId.of('Europe/Paris')) | '2026-12-24T10:15:30+01:00[Europe/Paris]'
        StandardScalar.ZONED_DATE_TIME         | "yyyy-MM-dd HH:mm VV"     | ZonedDateTime.of(2026, 12, 24, 10, 15, 0, 0, ZoneId.of('Europe/Paris')) | '2026-12-24 10:15 Europe/Paris'
        StandardScalar.YEAR_MONTH              | null                      | YearMonth.of(2026, 12)                                                 | '2026-12'
        StandardScalar.YEAR_MONTH              | 'MM/yyyy'                 | YearMonth.of(2026, 12)                                                 | '12/2026'
        StandardScalar.YEAR                    | null                      | Year.of(2026)                                                          | '2026'
        StandardScalar.YEAR                    | 'yyyy'                    | Year.of(2026)                                                          | '2026'
        StandardScalar.DURATION                | null                      | Duration.ofMinutes(90)                                                 | 'PT1H30M'
        StandardScalar.DURATION                | 'seconds'                 | Duration.ofSeconds(90)                                                 | 90L
        StandardScalar.DURATION                | 'millis'                  | Duration.ofMillis(1500)                                                | 1500L
        StandardScalar.PERIOD                  | null                      | Period.of(1, 2, 3)                                                     | 'P1Y2M3D'
    }

    void "#scalar rejects the input #input"() {
        given:
        def coercing = TimeScalars.coercing(scalar, scalar.getDefaultName(), format)

        when:
        coercing.parseValue(input, CONTEXT, Locale.ROOT)

        then:
        def e = thrown(CoercingParseValueException)
        e.message.startsWith(scalar.getDefaultName() + ': ')
        !e.message.contains('java.')

        where:
        scalar                          | format          | input
        StandardScalar.LOCAL_DATE       | null            | 'tomorrow'
        StandardScalar.LOCAL_DATE       | null            | '2026-13-01'
        StandardScalar.LOCAL_DATE       | null            | '2026-02-30'
        StandardScalar.LOCAL_DATE       | null            | '24/12/2026'
        StandardScalar.LOCAL_DATE       | null            | 20261224
        StandardScalar.LOCAL_DATE       | null            | ''
        StandardScalar.LOCAL_DATE       | 'dd/MM/yyyy'    | '2026-12-24'
        StandardScalar.LOCAL_DATE       | 'dd/MM/yyyy'    | '31/02/2026'
        StandardScalar.YEAR_MONTH       | 'MM/yyyy'       | '13/2026'
        StandardScalar.LOCAL_TIME       | null            | '25:00:00'
        StandardScalar.LOCAL_DATE_TIME  | null            | '2026-12-24'
        StandardScalar.OFFSET_DATE_TIME | null            | '2026-12-24T10:15:30'
        StandardScalar.ZONED_DATE_TIME  | null            | '2026-12-24T10:15:30+01:00[Nowhere/Land]'
        StandardScalar.INSTANT          | null            | '2026-12-24T10:15:30+01:00x'
        StandardScalar.INSTANT          | 'epoch-millis'  | '1700000000000'
        StandardScalar.INSTANT          | 'epoch-millis'  | 1.5d
        StandardScalar.INSTANT          | 'epoch-seconds' | Long.MAX_VALUE
        StandardScalar.YEAR_MONTH       | null            | '2026-1'
        StandardScalar.YEAR             | null            | 'year'
        StandardScalar.DURATION         | null            | '90 minutes'
        StandardScalar.DURATION         | 'seconds'       | 'PT1M'
        StandardScalar.PERIOD           | null            | 'P1X'
    }

    void "a literal of the wrong kind and a value that is not the Java type fail with the exception of their phase"() {
        given:
        def coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, 'LocalDate', null)

        when:
        coercing.parseLiteral(IntValue.of(5), CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT)

        then:
        thrown(CoercingParseLiteralException)

        when:
        coercing.serialize('2026-12-24', CONTEXT, Locale.ROOT)

        then:
        def e = thrown(CoercingSerializeException)
        e.message.startsWith('LocalDate: ')
        !e.message.contains('java.')
        !e.message.contains('String')
    }

    void "a string that cannot be written is named without its text: #scalar #format"() {
        when:
        TimeScalars.coercing(scalar, scalar.defaultName, format).serialize('held-back-value', CONTEXT, Locale.ROOT)

        then:
        def e = thrown(CoercingSerializeException)
        e.message.startsWith(scalar.defaultName + ': ')
        !e.message.contains('held-back-value')

        where:
        scalar                    | format
        StandardScalar.LOCAL_DATE | null
        StandardScalar.LOCAL_DATE | 'graphql-java-datetime'
        StandardScalar.DURATION   | 'seconds'
    }

    void "a pattern that cannot write the Java type fails when a value is written"() {
        when:
        TimeScalars.coercing(StandardScalar.LOCAL_DATE, 'LocalDate', 'HH:mm').serialize(LocalDate.of(2026, 12, 24), CONTEXT, Locale.ROOT)

        then:
        thrown(CoercingSerializeException)
    }

    void "the date fast path agrees with the ISO parser for expanded and unusual years"() {
        given:
        def coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, 'LocalDate', null)

        expect:
        coercing.parseValue(text, CONTEXT, Locale.ROOT) == LocalDate.parse(text)
        coercing.serialize(coercing.parseValue(text, CONTEXT, Locale.ROOT), CONTEXT, Locale.ROOT) == text

        where:
        text << ['0001-01-01', '9999-12-31', '+10000-01-01', '-0001-01-01', '2024-02-29']
    }

    void "the instant fast path agrees with Instant.parse for random instants, fractions and the edges of the calendar"() {
        given:
        def coercing = TimeScalars.coercing(StandardScalar.INSTANT, 'Instant', null)
        def random = new Random(46)
        def texts = ['0000-01-01T00:00:00Z', '1970-01-01T00:00:00Z', '1969-12-31T23:59:59.999999999Z', '2024-02-29T12:00:00Z',
                     '2100-02-28T23:59:59Z', '2000-02-29T00:00:00.5Z', '9999-12-31T23:59:59.123456Z', '2026-12-24T10:15:30.1Z']
        2000.times {
            def instant = Instant.ofEpochSecond(random.nextLong() % 253_402_300_800L, random.nextInt(1_000_000_000))
            if (instant.epochSecond >= -62_167_219_200L) {
                texts << instant.toString()
            }
        }

        expect:
        texts.every { coercing.parseValue(it, CONTEXT, Locale.ROOT) == Instant.parse(it) }
    }

    void "the instant writer agrees with Instant.toString, also outside the years the fast path writes"() {
        given:
        def coercing = TimeScalars.coercing(StandardScalar.INSTANT, 'Instant', null)
        def random = new Random(47)
        def instants = [Instant.EPOCH, Instant.MIN, Instant.MAX, Instant.parse('0000-01-01T00:00:00Z'), Instant.parse('-0001-12-31T23:59:59Z'),
                        Instant.parse('9999-12-31T23:59:59.999999999Z'), Instant.parse('+10000-01-01T00:00:00Z'),
                        Instant.parse('2024-02-29T00:00:00.120Z'), Instant.parse('2024-02-29T00:00:00.000120Z'),
                        Instant.parse('1900-03-01T05:06:07.000000001Z')]
        5000.times {
            instants << Instant.ofEpochSecond(random.nextLong() % 400_000_000_000L, random.nextInt(1_000_000_000))
        }

        expect:
        instants.every { coercing.serialize(it, CONTEXT, Locale.ROOT) == it.toString() }
    }

    void "a text that the instant fast path does not take is read, or refused, by the JDK parser"() {
        given:
        def coercing = TimeScalars.coercing(StandardScalar.INSTANT, 'Instant', null)

        expect:
        coercing.parseValue('2026-12-24T10:15:30+01:00', CONTEXT, Locale.ROOT) == Instant.parse('2026-12-24T09:15:30Z')
        coercing.parseValue('2016-12-31T23:59:60Z', CONTEXT, Locale.ROOT) == Instant.parse('2016-12-31T23:59:60Z')

        when:
        coercing.parseValue(text, CONTEXT, Locale.ROOT)

        then:
        thrown(CoercingParseValueException)

        where:
        text << ['2026-13-24T10:15:30Z', '2026-02-30T10:15:30Z', '2025-02-29T10:15:30Z', '2026-12-24T24:15:30Z', '2026-12-24T10:60:30Z',
                 '2026-12-24T10:15:30.1234567890Z', '2026-12-24 10:15:30Z', '2026-12-24T10:15:3xZ',
                 '2026-12-24T10:15:30', 'Z']
    }

    void "the old coercing methods agree with the new ones"() {
        given:
        def coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, 'LocalDate', null)

        expect:
        coercing.serialize(LocalDate.of(2026, 12, 24)) == '2026-12-24'
        coercing.parseValue('2026-12-24') == LocalDate.of(2026, 12, 24)
        coercing.parseLiteral(StringValue.of('2026-12-24')) == LocalDate.of(2026, 12, 24)
        coercing.valueToLiteral(LocalDate.of(2026, 12, 24)) instanceof StringValue
    }

    void "a format that a scalar does not have is rejected when the coercion is built"() {
        when:
        TimeScalars.coercing(scalar, scalar.getDefaultName(), format)

        then:
        thrown(IllegalArgumentException)

        where:
        scalar                    | format
        StandardScalar.PERIOD     | 'dd'
        StandardScalar.DURATION   | 'HH:mm'
        StandardScalar.LOCAL_DATE | 'not a pattern {'
    }


    void "valueToLiteral takes the external input of parseValue and writes it in the wire format"() {
        given:
        def coercing = TimeScalars.coercing(scalar, scalar.getDefaultName(), format)

        expect:
        coercing.valueToLiteral(input, CONTEXT, Locale.ROOT).value == literal

        where:
        scalar                    | format       | input                      | literal
        StandardScalar.LOCAL_DATE | null         | '2026-12-24'               | '2026-12-24'
        StandardScalar.LOCAL_DATE | null         | LocalDate.of(2026, 12, 24) | '2026-12-24'
        StandardScalar.LOCAL_DATE | 'dd/MM/yyyy' | '24/12/2026'               | '24/12/2026'
        StandardScalar.INSTANT    | null         | '2026-12-24T10:15:30Z'     | '2026-12-24T10:15:30Z'
    }

    void "a configured date pattern is strict and reads and writes the year as written"() {
        given:
        def coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, 'LocalDate', 'dd/MM/yyyy')

        expect:
        coercing.parseValue('24/12/2026', CONTEXT, Locale.ROOT) == LocalDate.of(2026, 12, 24)
        coercing.serialize(LocalDate.of(2026, 12, 24), CONTEXT, Locale.ROOT) == '24/12/2026'
    }

    void "an instant with nine fractional digits is read like Instant.parse"() {
        given:
        def coercing = TimeScalars.coercing(StandardScalar.INSTANT, 'Instant', null)

        expect:
        coercing.parseValue('2026-12-24T10:15:30.123456789Z', CONTEXT, Locale.ROOT) == Instant.parse('2026-12-24T10:15:30.123456789Z')
    }

    void "a pattern with an era keeps the year of era"() {
        given:
        def coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, 'LocalDate', "G yyyy-MM-dd")

        expect:
        [LocalDate.of(2026, 12, 24), LocalDate.of(0, 1, 1), LocalDate.of(-5, 3, 4)].every {
            coercing.parseValue(coercing.serialize(it, CONTEXT, Locale.ROOT), CONTEXT, Locale.ROOT) == it
        }
    }

    void "#scalar with the optional-section pattern #format reads #wire and writes #written"() {
        given:
        def coercing = TimeScalars.coercing(scalar, scalar.getDefaultName(), format)
        String era = java.time.format.DateTimeFormatter.ofPattern('G', Locale.ROOT).format(LocalDate.of(2026, 5, 1))

        expect: 'the era text is the one of the JDK, AD or CE'
        coercing.parseValue(wire.replace('{era}', era), CONTEXT, Locale.ROOT) == value
        coercing.parseValue(written.replace('{era}', era), CONTEXT, Locale.ROOT) == value
        coercing.serialize(value, CONTEXT, Locale.ROOT) == written.replace('{era}', era)

        where:
        scalar                         | format                        | wire                   | written                   | value
        StandardScalar.LOCAL_DATE      | '[G ]yyyy-MM-dd'              | '2026-05-01'           | '{era} 2026-05-01'           | LocalDate.of(2026, 5, 1)
        StandardScalar.LOCAL_DATE      | '[G ]yyyy-MM-dd'              | '{era} 2026-05-01'        | '{era} 2026-05-01'           | LocalDate.of(2026, 5, 1)
        StandardScalar.LOCAL_DATE      | 'yyyy-MM-dd[ G]'              | '2026-05-01'           | '2026-05-01 {era}'           | LocalDate.of(2026, 5, 1)
        StandardScalar.LOCAL_DATE_TIME | '[G ]yyyy-MM-dd HH:mm'        | '2026-05-01 10:15'     | '{era} 2026-05-01 10:15'     | LocalDateTime.of(2026, 5, 1, 10, 15)
        StandardScalar.OFFSET_DATE_TIME | '[G ]yyyy-MM-dd HH:mmXXX'    | '2026-05-01 10:15Z'    | '{era} 2026-05-01 10:15Z'    | OffsetDateTime.of(2026, 5, 1, 10, 15, 0, 0, ZoneOffset.UTC)
        StandardScalar.ZONED_DATE_TIME | '[G ]yyyy-MM-dd HH:mmXXX'     | '2026-05-01 10:15Z'    | '{era} 2026-05-01 10:15Z'    | ZonedDateTime.of(2026, 5, 1, 10, 15, 0, 0, ZoneOffset.UTC)
        StandardScalar.INSTANT         | '[G ]yyyy-MM-dd HH:mm:ss'     | '2026-05-01 10:15:30'  | '{era} 2026-05-01 10:15:30'  | Instant.parse('2026-05-01T10:15:30Z')
        StandardScalar.YEAR_MONTH      | '[G ]yyyy-MM'                 | '2026-05'              | '{era} 2026-05'              | YearMonth.of(2026, 5)
        StandardScalar.YEAR            | '[G ]yyyy'                    | '2026'                 | '{era} 2026'                 | Year.of(2026)
    }

    void "an optional section stays strict, so a date that does not exist is refused"() {
        given:
        def coercing = TimeScalars.coercing(StandardScalar.LOCAL_DATE, 'LocalDate', '[G ]yyyy-MM-dd')

        when:
        coercing.parseValue('2026-02-31', CONTEXT, Locale.ROOT)

        then:
        thrown(CoercingParseValueException)
    }
}
