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
package io.micronaut.graphql.tools.execution

import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import spock.lang.Specification

import java.time.Duration

/**
 * What reaches the configuration for {@code execution.field-timeouts}: a YAML source delivers the keys as written, a
 * properties source delivers them with capital letters and underscores turned into hyphens (the case cannot be restored from
 * them, so the keys are matched to the schema ignoring case, hyphens and underscores, see FieldTimeoutCoordinatesSpec).
 */
class FieldTimeoutKeysSpec extends Specification {

    static final List<String> COORDINATES = ['Query.getURL', 'Query.userID', 'HTTPThing.x', 'My_Type.my_field', 'URLInfo.HTTPCode',
                                             'Query.books', 'Book.title', 'Query.slowNonNull', 'Node.stuck', 'Mutation.addBook']

    static String canonical(String key) {
        key.toLowerCase().replace('-', '').replace('_', '')
    }

    void "property keys in brackets arrive hyphenated, and name the same coordinates ignoring case, hyphens and underscores"() {
        given:
        Map<String, Object> properties = ['micronaut.graphql.tools.eager-init': false]
        COORDINATES.each { properties['micronaut.graphql.tools.execution.field-timeouts[' + it + ']'] = '2s' }
        def context = ApplicationContext.run(properties, 'test')

        expect:
        context.getBean(GraphQLToolsConfiguration).execution.fieldTimeouts*.key.collect { canonical(it) }.toSet() == COORDINATES.collect { canonical(it) }.toSet()
        context.getBean(GraphQLToolsConfiguration).execution.fieldTimeouts*.value.every { it == Duration.ofSeconds(2) }

        cleanup:
        context?.close()
    }

    void "the keys of a YAML source arrive as written"() {
        given:
        def context = ApplicationContext.run('test', 'field-timeout-yaml')

        expect:
        context.getBean(GraphQLToolsConfiguration).execution.fieldTimeouts == COORDINATES.collectEntries { [(it): Duration.ofSeconds(2)] }

        cleanup:
        context?.close()
    }
}
