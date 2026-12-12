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
package io.micronaut.graphql.tools

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.manifest.BindingManifest
import io.micronaut.graphql.tools.binding.internal.finding.DefaultSeverities
import io.micronaut.graphql.tools.binding.internal.finding.Severity
import io.micronaut.graphql.tools.config.CheckSeverity
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.internal.wiring.GraphQLRuntimeWiringGenerator
import org.slf4j.LoggerFactory

/**
 * What the binding corpus cannot say about per-check severity (#86, #1433): the WARN log lines of a check at warn, the enum
 * binding of the settings and the default severity table. The verdicts (which check fails, which is listed in the manifest,
 * the validation of the settings, the removed keys, allow.findings) are cases under {@code severity/} and {@code startup/}
 * of the corpus of the processor module. The allow.findings and spelling rows of the checks that also fail at compile time
 * (unbound-resolver-method, unbound-enum-constant) stay here: the corpus soundness check cannot relax those codes at startup.
 */
class CheckSeveritySpec extends AbstractSpec {

    static final String SPEC_NAME = StrictModeSpec.SPEC_NAME
    static final String PREFIX = 'micronaut.graphql.tools.'

    static final Map<String, String> LINES = [
            'unbound-resolver-method': "!unbound-resolver-method ${StrictModeSpec.Query.name}#helper(java.lang.String)",
            'unbound-enum-constant'  : "!unbound-enum-constant ${StrictModeSpec.Color.name}#BLUE",
            'unused-dictionary-entry': "!unused-dictionary-entry Ghost = ${StrictModeSpec.Item.name}",
    ]
    static final String LEGACY = "!unbound-resolver-method ${StrictModeSpec.ItemResolver.name}#legacyName(${StrictModeSpec.Item.name})"

    ListAppender<ILoggingEvent> appender

    void setup() {
        appender = new ListAppender<>()
        appender.start()
        logger().addAppender(appender)
    }

    void cleanup() {
        logger().detachAppender(appender)
    }

    private static Logger logger() {
        return (Logger) LoggerFactory.getLogger(GraphQLRuntimeWiringGenerator)
    }

    private Throwable startFailure(Map config) {
        startContext(StrictModeSpec.SCHEMA, SPEC_NAME, config)
        try {
            getGraphQLBean()
            return null
        } catch (BeanInstantiationException e) {
            return e.cause
        }
    }

    void "the default table has every check at fail, and nothing else"() {
        expect:
        DefaultSeverities.TABLE.keySet() ==
                BindingCode.values().findAll { it.isCheck() }.toSet()
        DefaultSeverities.TABLE.values().every {
            it == Severity.FAIL
        }
        BindingCode.values().findAll { it.isCheck() }.every {
            DefaultSeverities.of(it, true) ==
                    Severity.FAIL &&
                    DefaultSeverities.of(it, false) ==
                    Severity.WARN
        }
    }

    void "with strict false every check warns once in the log with its code"() {
        when:
        def failure = startFailure([(PREFIX + 'strict'): false])

        then:
        failure == null
        appender.list.findAll { it.level == Level.WARN }*.formattedMessage.collect { it.substring(0, it.indexOf(']') + 1) }
                .sort() == ['[unbound-enum-constant]', '[unbound-resolver-method]', '[unused-dictionary-entry]']
    }

    void "an explicit fail wins over strict false: the other checks are warnings in the log"() {
        when:
        def failure = startFailure([(PREFIX + 'strict'): false, (PREFIX + 'checks.unbound-enum-constant'): 'fail'])

        then:
        failure != null
        appender.list.findAll { it.level == Level.WARN }.size() == 2
    }

    void "a check at warn logs one WARN line that names the setting, a check at ignore logs nothing (#code)"() {
        when:
        def failure = startFailure([(PREFIX + 'checks.' + code): 'warn'] + others(code))

        then:
        failure == null
        def warned = appender.list.findAll { it.level == Level.WARN && it.formattedMessage.startsWith("[${code}] ") }
        warned.size() == 1
        warned[0].formattedMessage.startsWith("[${code}] micronaut.graphql.tools.checks.${code} is warn, so the startup goes on:")

        where:
        code << ['unbound-resolver-method', 'unbound-enum-constant', 'unused-dictionary-entry']
    }

    void "a check at ignore logs no WARN line (#code)"() {
        when:
        def failure = startFailure([(PREFIX + 'checks.' + code): 'ignore'] + others(code))

        then:
        failure == null
        appender.list.findAll { it.level == Level.WARN && it.formattedMessage.startsWith("[${code}] ") }.isEmpty()

        where:
        code << ['unbound-resolver-method', 'unbound-enum-constant', 'unused-dictionary-entry']
    }

    private static Map others(String code) {
        ['unbound-resolver-method', 'unbound-enum-constant', 'unused-dictionary-entry']
                .findAll { it != code }.collectEntries { [(PREFIX + 'checks.' + it): 'ignore'] }
    }

    void "a manifest line pasted into allow.findings silences exactly that finding"() {
        when:
        def failure = startFailure([(PREFIX + 'allow.findings'): [LINES['unbound-resolver-method']]])

        then: 'the other findings still fail, this one is neither reported nor listed'
        failure instanceof SchemaBindingException
        failure.getCode() == BindingCode.STRICT_FINDINGS
        failure.codes.count(BindingCode.UNBOUND_RESOLVER_METHOD) == 1
        failure.problems.every { !it.contains('#helper(') }
        failure.problems.any { it.contains('#legacyName(') }
    }

    void "the lines of strict false, pasted into allow.findings, accept every finding with no warning and no manifest line"() {
        given: 'the lines that the manifest of strict false has'
        startContext(StrictModeSpec.SCHEMA, SPEC_NAME, [(PREFIX + 'strict'): false])
        getGraphQLBean()
        def lines = applicationContext.getBean(BindingManifest).diagnostics.toList()
        applicationContext.close()
        appender.list.clear()

        when:
        def failure = startFailure([(PREFIX + 'allow.findings'): lines])

        then:
        lines.size() == 4
        failure == null
        applicationContext.getBean(BindingManifest).diagnostics.isEmpty()
        appender.list.findAll { it.level == Level.WARN }.isEmpty()
    }

    void "an allow.findings entry for a check at ignore has no effect and fails the startup"() {
        when:
        def failure = startFailure([(PREFIX + 'checks.unbound-enum-constant'): 'ignore',
                                    (PREFIX + 'allow.findings')                 : [LINES['unbound-enum-constant']]])

        then:
        failure instanceof SchemaBindingException
        failure.getCode() == BindingCode.INVALID_ALLOW_FINDINGS
        failure.problems[0].contains('has no effect, micronaut.graphql.tools.checks.unbound-enum-constant is ignore')
        failure.message.startsWith('[invalid-allow-findings] ')
    }

    void "check names are accepted in the forms Micronaut normalizes"() {
        when:
        def failure = startFailure([(PREFIX + 'checks'): ['unboundEnumConstant': 'ignore', 'unbound-resolver-method': 'ignore',
                                                         'unused_dictionary_entry': 'ignore']])

        then:
        failure == null
    }

    void "the severity binds to the enum in several spellings (#spelling)"() {
        when:
        startContext(StrictModeSpec.SCHEMA, SPEC_NAME, [(PREFIX + 'checks.unbound-resolver-method'): spelling])

        then:
        applicationContext.getBean(GraphQLToolsConfiguration).checks == ['unbound-resolver-method': expected]

        where:
        spelling | expected
        'FAIL'   | CheckSeverity.FAIL
        'fail'   | CheckSeverity.FAIL
        'Warn'   | CheckSeverity.WARN
        'ignore' | CheckSeverity.IGNORE
    }

    void "the precedence binds to the enum in several spellings (#spelling)"() {
        when:
        startContext(StrictModeSpec.SCHEMA, SPEC_NAME, [(PREFIX + 'precedence'): spelling])

        then:
        applicationContext.getBean(GraphQLToolsConfiguration).precedence == expected

        where:
        spelling         | expected
        'FAIL'           | GraphQLToolsConfiguration.Precedence.FAIL
        'property-first' | GraphQLToolsConfiguration.Precedence.PROPERTY_FIRST
        'PROPERTY_FIRST' | GraphQLToolsConfiguration.Precedence.PROPERTY_FIRST
        'resolver_first' | GraphQLToolsConfiguration.Precedence.RESOLVER_FIRST
    }

    void "an invalid precedence fails the startup with the property and the valid values"() {
        when:
        startContext(StrictModeSpec.SCHEMA, SPEC_NAME, [(PREFIX + 'precedence'): 'sometimes'])
        getGraphQLBean()

        then:
        def e = thrown(Exception)
        def messages = []
        for (Throwable t = e; t != null; t = t.cause) {
            messages << t.message
        }
        def message = messages.join('\n')
        message.contains('micronaut.graphql.tools.precedence')
        message.contains('fail, resolver-first or property-first')
    }
}
