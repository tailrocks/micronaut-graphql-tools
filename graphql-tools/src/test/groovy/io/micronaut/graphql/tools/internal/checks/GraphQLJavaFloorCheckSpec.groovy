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
package io.micronaut.graphql.tools.internal.checks

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Requires
import io.micronaut.context.annotation.Value
import io.micronaut.context.exceptions.ConfigurationException
import io.micronaut.core.value.PropertyResolver
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.StrictModeSpec
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory

import java.nio.file.Files
import java.nio.file.Paths

/**
 * The startup check of the graphql-java version (#1796): the comparison with the floor of the line, the floor that the build
 * generates from the version catalog, and the three settings of {@code checks.graphql-java-floor} in a started context. The running
 * version of a context feature comes from the property {@code spec.running-graphql-java}, which {@link RunningGraphQLJava} reads
 * through the package-private constructor, so that no feature depends on the graphql-java that the classpath holds.
 */
class GraphQLJavaFloorCheckSpec extends AbstractSpec {

    static final String RUNNING = 'spec.running-graphql-java'
    static final String SETTING = 'micronaut.graphql.tools.checks.graphql-java-floor'

    ListAppender<ILoggingEvent> appender
    Level level

    void setup() {
        appender = new ListAppender<>()
        appender.start()
        level = logger().level
        logger().level = Level.DEBUG
        logger().addAppender(appender)
    }

    void cleanup() {
        logger().detachAppender(appender)
        logger().level = level
    }

    private static Logger logger() {
        return (Logger) LoggerFactory.getLogger(GraphQLJavaFloorCheck)
    }

    private List<String> lines(Level level) {
        appender.list.findAll { it.level == level }*.formattedMessage
    }

    void "the version #running is #verdict the floor #floor"() {
        expect:
        GraphQLJavaFloorCheck.compare(running, floor) == verdict

        where:
        running            | floor  | verdict
        '22.3'             | '23.1' | GraphQLJavaFloorCheck.Comparison.BELOW
        '23.0'             | '23.1' | GraphQLJavaFloorCheck.Comparison.BELOW
        '23.0.9'           | '23.1' | GraphQLJavaFloorCheck.Comparison.BELOW
        '9.9'              | '23.1' | GraphQLJavaFloorCheck.Comparison.BELOW
        '23.1'             | '23.1' | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
        '23.1.0'           | '23.1' | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
        '23.1.1'           | '23.1' | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
        '23.2'             | '23.1' | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
        '24.0'             | '23.1' | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
        '26.2'             | '23.1' | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
        '100.0'            | '23.1' | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
        '23.10'            | '23.9' | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
        '23.9'             | '23.10' | GraphQLJavaFloorCheck.Comparison.BELOW
    }

    void "a suffix is ignored: #running is #verdict the floor 23.1"() {
        expect:
        GraphQLJavaFloorCheck.compare(running, '23.1') == verdict

        where:
        running             | verdict
        '23.1-SNAPSHOT'     | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
        '23.1.0.SNAPSHOT'   | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
        '24.0-acme.3'       | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
        '22.3-SNAPSHOT'     | GraphQLJavaFloorCheck.Comparison.BELOW
        '22.3.1-rc1'        | GraphQLJavaFloorCheck.Comparison.BELOW
        '23.0+build.5'      | GraphQLJavaFloorCheck.Comparison.BELOW
        // the Bundle-Version of a graphql-java branch build
        '230521.0.0.nf-execution' | GraphQLJavaFloorCheck.Comparison.NOT_BELOW
    }

    void "the version '#running' cannot be compared"() {
        expect:
        GraphQLJavaFloorCheck.compare(running, '23.1') == GraphQLJavaFloorCheck.Comparison.UNPARSEABLE

        where:
        running << ['unknown', '', ' ', '23', 'v23.1', 'latest', '230521-nf-execution', '2023-01-24T02-11-56-babda5f',
                    'graphql-java', '99999999999999999999.1', '23.99999999999999999999',
                    // the Bundle-Version and the Maven version of graphql-java nightly builds, which carry no release number
                    '0.0.0.2025-09-15T00-00-07-f14da69', '0.0.0-2024-01-10T00-08-44-f6fe760', '0.0']
    }

    void "the floor is the floor-graphql-java version of the version catalog, which the floor leg of the build tests"() {
        given:
        def catalog = Files.readAllLines(Paths.get(System.getProperty('docs.root'), 'gradle', 'libs.versions.toml'))
        def declared = catalog.findResults { (it =~ /^floor-graphql-java\s*=\s*"([^"]+)"/).with { matches() ? group(1) : null } }

        expect:
        declared.size() == 1
        GraphQLJavaFloorVersion.VALUE == declared.first()
    }

    void "a graphql-java older than the floor logs one WARN line that names the versions and the setting"() {
        when:
        startContext(null, null, [(RUNNING): '22.3'])

        then:
        def warned = lines(Level.WARN)
        warned.size() == 1
        warned[0].contains('graphql-java 22.3')
        warned[0].contains(GraphQLJavaFloorVersion.VALUE)
        warned[0].contains(SETTING)
        !warned[0].contains('\n')
        lines(Level.DEBUG).isEmpty()
    }

    void "warn is the default and an explicit warn is the same"() {
        when:
        startContext(null, null, [(RUNNING): '22.3', (SETTING): 'warn'])

        then:
        lines(Level.WARN).size() == 1
    }

    void "fail stops the startup with the message of the WARN line"() {
        given:
        startContext(null, null, [(RUNNING): '22.3'])
        def warning = lines(Level.WARN).first()
        applicationContext.close()
        appender.list.clear()

        when:
        startContext(null, null, [(RUNNING): '22.3', (SETTING): 'fail'])

        then:
        def e = thrown(Exception)
        causes(e).any { it == warning }
        lines(Level.WARN).isEmpty()
    }

    private static List<String> causes(Throwable failure) {
        def messages = []
        for (Throwable t = failure; t != null; t = t.cause) {
            messages << t.message
        }
        return messages
    }

    void "ignore logs nothing"() {
        when:
        startContext(null, null, [(RUNNING): '22.3', (SETTING): 'ignore'])

        then:
        appender.list.isEmpty()
    }

    void "the setting is read in any case"() {
        when:
        startContext(null, null, [(RUNNING): '22.3', (SETTING): 'IGNORE'])

        then:
        appender.list.isEmpty()
    }

    void "nothing is logged for #running, at the floor or above, whatever the setting (#setting)"() {
        when:
        startContext(null, null, [(RUNNING): running, (SETTING): setting])

        then:
        appender.list.isEmpty()

        where:
        [running, setting] << [[GraphQLJavaFloorVersion.VALUE, '24.0', '26.2'], ['warn', 'fail', 'ignore']].combinations()
    }

    void "an unparseable version (#running) logs one DEBUG line and never fails, at #setting"() {
        when:
        startContext(null, null, [(RUNNING): running, (SETTING): setting])

        then:
        lines(Level.WARN).isEmpty()
        lines(Level.ERROR).isEmpty()
        def debugged = lines(Level.DEBUG)
        debugged.size() == 1
        debugged[0].contains(running)
        debugged[0].contains(GraphQLJavaFloorVersion.VALUE)

        where:
        [running, setting] << [['unknown', '0.0.0.2025-09-15T00-00-07-f14da69'], ['warn', 'fail']].combinations()
    }

    void "the graphql-java of the classpath, which the leg of the build selects, is not below the floor of the line: no WARN line"() {
        when:
        startContext(null, null, [(SETTING): 'fail'])

        then:
        lines(Level.WARN).isEmpty()
        lines(Level.ERROR).isEmpty()
        // a graphql-java whose jar holds no version (26.x has no Bundle-Version) is logged at DEBUG, once, and compared with nothing
        lines(Level.DEBUG).size() <= 1
    }

    void "the setting is a check of the checks map that the binding accepts, and a value that is no severity is refused"() {
        when:
        startContext(StrictModeSpec.SCHEMA, StrictModeSpec.SPEC_NAME,
                [(RUNNING): '22.3', (SETTING): 'ignore', 'micronaut.graphql.tools.strict': false])
        getGraphQLBean()

        then:
        notThrown(Exception)
        appender.list.isEmpty()

        when:
        applicationContext.close()
        startContext(StrictModeSpec.SCHEMA, StrictModeSpec.SPEC_NAME, [(RUNNING): '22.3', (SETTING): 'sometimes'])
        getGraphQLBean()

        then:
        thrown(Exception)
    }

    void "a value that is no severity stops the startup with no schema and no binder bean, and names the key and the severities"() {
        when:
        startContext(null, null, [(RUNNING): running, (SETTING): 'sometimes'])

        then:
        def e = thrown(Exception)
        causes(e).any { it.contains(SETTING) && it.contains('sometimes') && it.contains('fail, warn, ignore') }
        lines(Level.WARN).isEmpty()

        where:
        running << ['22.3', GraphQLJavaFloorVersion.VALUE]
    }

    void "the check of the library itself, with no replacement, refuses a value that is no severity too"() {
        when:
        startContext(null, null, [(SETTING): 'sometimes'])

        then:
        def e = thrown(Exception)
        causes(e).any { it.contains(SETTING) && it.contains('"sometimes" is not a severity') }
    }

    void "the spellings of the key that the binding accepts are read the same way"() {
        when:
        startContext(null, null, [(RUNNING): '22.3', (key): value])

        then:
        lines(Level.WARN).size() == expectedWarnings

        where:
        key                                                 | value    | expectedWarnings
        'micronaut.graphql.tools.checks.graphql-java-floor' | 'warn'   | 1
        'micronaut.graphql.tools.checks.graphql_java_floor' | 'warn'   | 1
        'micronaut.graphql.tools.checks.graphql_java_floor' | 'IGNORE' | 0
    }

    void "the failure of fail comes out of the startup of the context itself, not out of a bean lookup: the context is not left running"() {
        when:
        startContext(null, null, [(RUNNING): '22.3', (SETTING): 'fail'])

        then:
        def e = thrown(ConfigurationException)
        e.message.contains('graphql-java 22.3')
        e.message.contains(SETTING)
        lines(Level.WARN).isEmpty()
    }

    @Requires(property = GraphQLJavaFloorCheckSpec.RUNNING)
    @Replaces(GraphQLJavaFloorCheck)
    @Singleton
    static class RunningGraphQLJava extends GraphQLJavaFloorCheck {
        RunningGraphQLJava(GraphQLToolsConfiguration configuration, PropertyResolver resolver,
                           @Value('${spec.running-graphql-java}') String running) {
            super(configuration, resolver, { running })
        }
    }

}
