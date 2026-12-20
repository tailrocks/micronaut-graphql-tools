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
package io.micronaut.graphql.tools.client.testing

import io.micronaut.graphql.tools.client.testing.fixtures.FixtureProbe
import spock.lang.Specification

import java.net.ConnectException

/** The JUnit 5 extension, run through the engine test kit on fixture classes that the Gradle test task does not discover. */
class GraphQLStubExtensionSpec extends Specification {

    private static Map run(String fixture, Map<String, String> parameters = [:]) {
        FixtureProbe.run(fixture, parameters)
    }

    void "a static field gives one server to the class, reset after each test, and closes it after the class"() {
        when:
        def result = run('PerClassFixture')

        then:
        result.failures == []
        result.succeeded == 3
        def servers = result.servers
        servers.size() == 3
        servers.unique(false) { a, b -> a.is(b) ? 0 : 1 }.size() == 1

        when:
        Wire.post(servers.first().endpoint)

        then:
        thrown(ConnectException)
    }

    void "an instance field gives each test a new server on a new port, closed after the test"() {
        when:
        def result = run('PerTestFieldFixture')

        then:
        result.failures == []
        result.succeeded == 3
        result.servers*.port.unique().size() == 3

        when:
        Wire.post(result.servers.first().endpoint)

        then:
        thrown(ConnectException)
    }

    void "the annotation gives each test a new server, on /graphql, injected into tests and lifecycle methods"() {
        when:
        def result = run('ExtendWithFixture')

        then:
        result.failures == []
        result.succeeded == 3
        result.servers*.port.unique().size() == 3
        result.servers.every { it.endpoint.path == '/graphql' }
    }

    void "four concurrent tests with the annotation each see only their own requests"() {
        when:
        def result = run('ParallelFixture', ['junit.jupiter.execution.parallel.enabled'          : 'true',
                                              'junit.jupiter.execution.parallel.mode.default'     : 'concurrent',
                                              'junit.jupiter.execution.parallel.config.strategy'  : 'fixed',
                                              'junit.jupiter.execution.parallel.config.fixed.parallelism': '4'])

        then:
        result.failures == []
        result.succeeded == 4
        result.servers*.port.unique().size() == 4
    }

    void "a parameter that is not a server fails the test and names the parameter"() {
        when:
        def result = run('UnsupportedParameterFixture')

        then:
        result.succeeded == 0
        result.failures.size() == 1
        result.failures.first().contains('String')
        result.failures.first().contains('ParameterResolver')
    }

    void "a nested class shares the server of the class that registers the extension"() {
        when:
        def result = run('NestedFixture')

        then:
        result.failures == []
        result.succeeded == 2
        result.servers.unique(false) { a, b -> a.is(b) ? 0 : 1 }.size() == 1
    }

    void "an instance field under the per-class lifecycle gives the class one server, reset after each test, closed after the class"() {
        when:
        def result = run('PerClassInstanceFieldFixture')

        then:
        result.failures == []
        result.succeeded == 3
        result.servers.size() == 3
        result.servers.unique(false) { a, b -> a.is(b) ? 0 : 1 }.size() == 1

        when:
        Wire.post(result.servers.first().endpoint)

        then:
        thrown(ConnectException)
    }

    void "a rule set in a BeforeAll method answers the first test only, because the server is reset after each test: #fixture"() {
        when:
        def result = run(fixture)

        then:
        result.failures == []
        result.succeeded == 2

        where:
        fixture << ['BeforeAllRuleFixture', 'PerClassBeforeAllRuleFixture']
    }

    void "getServer fails with the documented exception once the run is over, whatever the scope of the server"() {
        when:
        def result = run(fixture)
        result.extension.server

        then:
        result.failures == []
        def failure = thrown(IllegalStateException)
        failure.message.contains('no stub server is running')

        where:
        fixture << ['PerClassFixture', 'PerTestFieldFixture', 'PerClassInstanceFieldFixture', 'NestedFixture']
    }

    void "getServer fails outside a test"() {
        when:
        io.micronaut.graphql.tools.client.testing.junit.GraphQLStubExtension.forEndpoint('/graphql').server

        then:
        thrown(IllegalStateException)
    }
}
