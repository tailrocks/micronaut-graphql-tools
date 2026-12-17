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

import graphql.language.StringValue
import graphql.schema.Coercing
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.scalars.internal.StandardScalarsFactory
import org.slf4j.LoggerFactory
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping
import spock.lang.Specification

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/**
 * The keys that select the graphql-java-datetime wire: the profile of the module, the override of a scalar, the Date scalar and the
 * zone conversion. The values of the coercions are in the differential spec; this one checks that each key reaches them.
 */
class CompatibilityConfigurationSpec extends Specification {

    static final String PREFIX = 'micronaut.graphql.tools.scalars.'

    private static Map<String, GraphQLScalarMapping> mappings(Map<String, Object> properties) {
        def context = ApplicationContext.run(properties.collectEntries { key, value -> [(PREFIX + key): value] } + ['micronaut.graphql.tools.eager-init': false], 'test')
        try {
            return context.getBeansOfType(GraphQLScalarMapping).collectEntries { [(it.name): it] }
        } finally {
            context.close()
        }
    }

    private static Coercing coercing(Map<String, GraphQLScalarMapping> mappings, String name) {
        mappings[name].scalarType.coercing
    }

    void "the default is the ISO wire, strict on read, and the scalars have no description of another wire"() {
        when:
        def mappings = mappings([:])
        def dateTime = coercing(mappings, 'LocalDateTime')

        then:
        dateTime.serialize(LocalDateTime.of(2017, 7, 9, 11, 54, 42, 120_000_000)) == '2017-07-09T11:54:42.12'
        dateTime.parseValue('2017-07-09T11:54:42') == LocalDateTime.of(2017, 7, 9, 11, 54, 42)
        coercing(mappings, 'LocalDate').parseValue('2017-07-09') == LocalDate.of(2017, 7, 9)
        mappings['LocalDateTime'].scalarType.description.endsWith('iso')

        when:
        dateTime.parseValue('2017-07-09T11:54:42Z')

        then:
        thrown(graphql.schema.CoercingParseValueException)

        when:
        coercing(mappings, 'YearMonth').parseValue('2017-7')

        then:
        thrown(graphql.schema.CoercingParseValueException)
        !mappings.containsKey('Date')
    }

    void "compatibility = graphql-java-datetime gives the date and time scalars of graphql-java-datetime their wire"() {
        when:
        def mappings = mappings(['compatibility': value])

        then:
        coercing(mappings, 'LocalDateTime').serialize(LocalDateTime.of(2017, 7, 9, 11, 54, 42, 120_000_000)) == '2017-07-09T11:54:42.120Z'
        coercing(mappings, 'LocalDateTime').parseValue('2017-07-09T11:54:42+02:00') == LocalDateTime.of(2017, 7, 9, 9, 54, 42)
        coercing(mappings, 'LocalDateTime').parseValue('2017-07-09') == LocalDateTime.of(2017, 7, 9, 0, 0)
        coercing(mappings, 'LocalDate').parseValue('2017-07-09T23:59:59Z') == LocalDate.of(2017, 7, 9)
        coercing(mappings, 'LocalDate').serialize('2017-07-09') == '2017-07-09'
        coercing(mappings, 'YearMonth').parseValue('2017-7') == YearMonth.of(2017, 7)
        coercing(mappings, 'Duration').parseValue('P1DT3H') == Duration.ofHours(27)
        coercing(mappings, 'LocalDateTime').parseLiteral(StringValue.of('2017-07-09T11:54:42Z')) == LocalDateTime.of(2017, 7, 9, 11, 54, 42)
        mappings['LocalDateTime'].scalarType.description == 'A LocalDateTime in the format graphql-java-datetime'

        and: 'a scalar that graphql-java-datetime has not stays on its own wire'
        coercing(mappings, 'Instant').serialize(Instant.parse('2017-07-09T11:54:42Z')) == '2017-07-09T11:54:42Z'
        mappings['Instant'].scalarType.description == 'A Instant in the format iso'

        and: 'the Date scalar is still off'
        !mappings.containsKey('Date')

        where:
        value << ['graphql-java-datetime', 'GRAPHQL_JAVA_DATETIME']
    }

    void "compatibility = none is the default"() {
        expect:
        coercing(mappings(['compatibility': 'none']), 'LocalDateTime').serialize(LocalDateTime.of(2017, 7, 9, 11, 54, 42)) == '2017-07-09T11:54:42'
    }

    void "the format of a scalar overrides the profile, in both directions"() {
        when:
        def strict = mappings(['compatibility': 'graphql-java-datetime', 'local-date-time.format': 'iso'])
        def lenient = mappings(['local-date-time.format': 'graphql-java-datetime'])

        then: 'iso under the profile is the strict ISO wire of that scalar only'
        coercing(strict, 'LocalDateTime').serialize(LocalDateTime.of(2017, 7, 9, 11, 54, 42)) == '2017-07-09T11:54:42'
        coercing(strict, 'LocalDate').parseValue('2017-07-09T23:59:59Z') == LocalDate.of(2017, 7, 9)
        strict['LocalDateTime'].scalarType.description.endsWith('iso')

        and: 'graphql-java-datetime without the profile is the wire of that scalar only'
        coercing(lenient, 'LocalDateTime').serialize(LocalDateTime.of(2017, 7, 9, 11, 54, 42)) == '2017-07-09T11:54:42Z'
        coercing(lenient, 'LocalDateTime').parseValue('2017-07-09') == LocalDateTime.of(2017, 7, 9, 0, 0)
        coercing(lenient, 'LocalDate').serialize(LocalDate.of(2017, 7, 9)) == '2017-07-09'

        when:
        coercing(lenient, 'LocalDate').parseValue('2017-07-09T23:59:59Z')

        then:
        thrown(graphql.schema.CoercingParseValueException)
    }

    void "a custom pattern under the profile is tried first, and the ISO shapes are read after it"() {
        when:
        def date = coercing(mappings(['compatibility': 'graphql-java-datetime', 'local-date.format': 'dd/MM/yyyy']), 'LocalDate')

        then:
        date.serialize(LocalDate.of(2017, 7, 9)) == '09/07/2017'
        date.parseValue('09/07/2017') == LocalDate.of(2017, 7, 9)
        date.parseValue('2017-07-09') == LocalDate.of(2017, 7, 9)

        when: 'without the profile the pattern replaces the ISO form'
        coercing(mappings(['local-date.format': 'dd/MM/yyyy']), 'LocalDate').parseValue('2017-07-09')

        then:
        thrown(graphql.schema.CoercingParseValueException)
    }

    void "the Date scalar is on when date.enabled is true, in either profile, and writes and reads the instant"() {
        when:
        def mappings = mappings(['date.enabled': true] + extra)
        def date = coercing(mappings, 'Date')

        then:
        mappings['Date'].isOutputClass(Date)
        mappings['Date'].isOutputClass(java.sql.Timestamp)
        date.serialize(new Date(1499601282123L)) == '2017-07-09T11:54:42.123Z'
        date.parseValue('2017-07-09T11:54:42+02:00') == Date.from(Instant.parse('2017-07-09T09:54:42Z'))
        date.parseValue('2017-07-09') == Date.from(Instant.parse('2017-07-09T00:00:00Z'))
        mappings['Date'].scalarType.description == 'A Date in the format graphql-java-datetime'

        where:
        extra << [[:], ['compatibility': 'graphql-java-datetime']]
    }

    void "the Date scalar can be renamed"() {
        expect:
        mappings(['date.enabled': true, 'date.name': 'Timestamp']).containsKey('Timestamp')
    }

    void "a fixed zone converts a LocalDateTime on write and read and a LocalDate on read, when the conversion is on"() {
        when:
        def mappings = mappings(['compatibility': 'graphql-java-datetime', 'zone-conversion-enabled': true, 'zone': 'Asia/Tokyo'])
        def dateTime = coercing(mappings, 'LocalDateTime')

        then: 'the wall clock of Tokyo is written as the UTC instant, and the UTC instant is read as the wall clock of Tokyo'
        dateTime.serialize(LocalDateTime.of(2017, 7, 9, 11, 54, 42)) == '2017-07-09T02:54:42Z'
        dateTime.parseValue('2017-07-09T02:54:42Z') == LocalDateTime.of(2017, 7, 9, 11, 54, 42)
        dateTime.parseValue('2017-07-09') == LocalDateTime.of(2017, 7, 9, 0, 0)
        coercing(mappings, 'LocalDate').parseValue('2017-07-09T20:00:00Z') == LocalDate.of(2017, 7, 10)
        coercing(mappings, 'LocalDate').serialize(LocalDate.of(2017, 7, 9)) == '2017-07-09'

        and: 'the other scalars do not convert'
        coercing(mappings, 'OffsetDateTime').serialize(java.time.OffsetDateTime.parse('2017-07-09T11:54:42+02:00')) == '2017-07-09T11:54:42+02:00'
    }

    void "the zone is a region or an offset"() {
        expect:
        coercing(mappings(['compatibility': 'graphql-java-datetime', 'zone-conversion-enabled': true, 'zone': zone]), 'LocalDateTime')
                .serialize(LocalDateTime.of(2017, 7, 9, 11, 54, 42)) == wire

        where:
        zone               | wire
        'Europe/Paris'     | '2017-07-09T09:54:42Z'
        '-05:30'           | '2017-07-09T17:24:42Z'
        'UTC'              | '2017-07-09T11:54:42Z'
    }

    void "the zone conversion needs a compatibility wire: the ISO wire never converts"() {
        when:
        def mappings = mappings(['zone-conversion-enabled': true, 'zone': 'Asia/Tokyo'])

        then:
        coercing(mappings, 'LocalDateTime').serialize(LocalDateTime.of(2017, 7, 9, 11, 54, 42)) == '2017-07-09T11:54:42'
        coercing(mappings, 'LocalDateTime').parseValue('2017-07-09T11:54:42') == LocalDateTime.of(2017, 7, 9, 11, 54, 42)
    }

    void "the conversion applies to a scalar that selects the wire with its own format"() {
        expect:
        coercing(mappings(['zone-conversion-enabled': true, 'zone': 'Asia/Tokyo', 'local-date-time.format': 'graphql-java-datetime']), 'LocalDateTime')
                .serialize(LocalDateTime.of(2017, 7, 9, 11, 54, 42)) == '2017-07-09T02:54:42Z'
    }

    void "without a zone the conversion uses the default zone of the JVM, at the time of the conversion"() {
        given:
        def before = TimeZone.getDefault()
        def dateTime = coercing(mappings(['compatibility': 'graphql-java-datetime', 'zone-conversion-enabled': true]), 'LocalDateTime')

        when:
        TimeZone.setDefault(TimeZone.getTimeZone('Asia/Tokyo'))
        def tokyo = dateTime.serialize(LocalDateTime.of(2017, 7, 9, 11, 54, 42))
        TimeZone.setDefault(TimeZone.getTimeZone('Europe/Paris'))
        def paris = dateTime.serialize(LocalDateTime.of(2017, 7, 9, 11, 54, 42))

        then:
        tokyo == '2017-07-09T02:54:42Z'
        paris == '2017-07-09T09:54:42Z'

        cleanup:
        TimeZone.setDefault(before)
    }

    void "the keys of the module are bound"() {
        when:
        def context = ApplicationContext.run([(PREFIX + 'compatibility'): 'graphql-java-datetime', (PREFIX + 'zone-conversion-enabled'): true,
                                              (PREFIX + 'zone')         : 'Europe/Paris', (PREFIX + 'date.enabled'): true,
                                              'micronaut.graphql.tools.eager-init': false], 'test')
        ScalarsConfiguration configuration = context.getBean(ScalarsConfiguration)
        def date
        try {
            date = context.getBeansOfType(GraphQLScalarMapping)*.name.contains('Date')
        } finally {
            context.close()
        }

        then:
        configuration.compatibility == ScalarCompatibility.GRAPHQL_JAVA_DATETIME
        configuration.zoneConversionEnabled
        configuration.zone == java.time.ZoneId.of('Europe/Paris')
        configuration.scalars.keySet() == ['date'] as Set
        configuration.get(StandardScalar.DATE).enabled
        date
    }

    void "a zone setting without a graphql-java-datetime wire logs a warning, and one with a wire does not"() {
        given:
        def logger = (Logger) LoggerFactory.getLogger(StandardScalarsFactory)
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        logger.addAppender(appender)

        when:
        mappings(properties)

        then:
        appender.list.findAll { it.level == Level.WARN && it.formattedMessage.contains('no scalar has the graphql-java-datetime wire') }.size() == warnings

        cleanup:
        logger.detachAppender(appender)

        where:
        properties                                                                                          | warnings
        ['zone-conversion-enabled': true]                                                                   | 1
        ['zone': 'Asia/Tokyo']                                                                              | 1
        ['zone-conversion-enabled': true, 'compatibility': 'graphql-java-datetime']                         | 0
        ['zone': 'Asia/Tokyo', 'local-date-time.format': 'graphql-java-datetime']                           | 0
        [:]                                                                                                 | 0
    }

    void "the zone is converted from its text, a region, an offset or UTC, and a text that is not a zone fails the startup with the text"() {
        expect:
        ['Europe/Paris', '+02:00', 'UTC'].every { text ->
            def context = ApplicationContext.run([(PREFIX + 'zone'): text, 'micronaut.graphql.tools.eager-init': false], 'test')
            try {
                context.getBean(ScalarsConfiguration).zone == java.time.ZoneId.of(text)
            } finally {
                context.close()
            }
        }

        when:
        mappings(['zone': 'Nowhere/Land'])

        then:
        def e = thrown(Exception)
        e.message.contains('Nowhere/Land')
    }

    void "the defaults of the keys of the module"() {
        when:
        def context = ApplicationContext.run(['micronaut.graphql.tools.eager-init': false], 'test')
        ScalarsConfiguration configuration = context.getBean(ScalarsConfiguration)
        context.close()

        then:
        configuration.compatibility == ScalarCompatibility.NONE
        !configuration.zoneConversionEnabled
        configuration.zone == null
    }

    void "#key = '#value' fails with a message that names the key"() {
        when:
        mappings([(key): value])

        then:
        def e = thrown(Exception)
        e.message.contains(PREFIX + key)

        where:
        key                         | value
        'compatibility'             | 'legacy'
        'instant.format'            | 'graphql-java-datetime'
        'zoned-date-time.format'    | 'graphql-java-datetime'
        'date.format'               | 'graphql-java-datetime'
        'date.format'               | 'iso'
        'json.format'               | 'graphql-java-datetime'
    }

    void "a key under the prefix that is not a key of the module is still rejected, and the message lists the keys of the module"() {
        when:
        mappings(['compatibilty': 'graphql-java-datetime'])

        then:
        def e = thrown(Exception)
        e.message.contains(PREFIX + 'compatibilty')
        ['compatibility', 'zone-conversion-enabled', 'zone', 'enabled'].every { e.message.contains(it) }
    }

    void "a key under a scalar that is not one of its properties is still rejected"() {
        when:
        mappings(['local-date.zone': 'Asia/Tokyo'])

        then:
        def e = thrown(Exception)
        e.message.contains(PREFIX + 'local-date.zone')
    }

    void "the master switch turns the module off whatever the profile"() {
        expect:
        mappings(['enabled': false, 'compatibility': 'graphql-java-datetime']).isEmpty()
    }

}
