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
package io.micronaut.graphql.tools.config

import io.micronaut.context.ApplicationContext
import spock.lang.Specification

import java.time.Duration

/**
 * Micronaut 5 reads one key from several property sources and lets the source with the higher precedence win; it does not
 * refuse a key that two sources define. The library's configuration loads from such a setup (the same key in an
 * {@code application-*.yml} and in an {@code application-*.properties}, as an application that migrates between the formats
 * has it) and from a key set in a source and overridden by a property of the context.
 */
class DuplicateConfigurationSpec extends Specification {

    void "a key that a YAML source and a properties source both define loads, and the properties source wins"() {
        given:
        def context = ApplicationContext.run('test', 'duplicate-keys')

        expect:
        context.getBean(GraphQLToolsConfiguration).execution.fieldTimeout == Duration.ofSeconds(7)

        cleanup:
        context?.close()
    }

    void "a key that a source defines and the context overrides loads, and the context wins"() {
        given:
        def context = ApplicationContext.run(['micronaut.graphql.tools.execution.field-timeout': '9s'], 'test', 'duplicate-keys')

        expect:
        context.getBean(GraphQLToolsConfiguration).execution.fieldTimeout == Duration.ofSeconds(9)

        cleanup:
        context?.close()
    }
}
