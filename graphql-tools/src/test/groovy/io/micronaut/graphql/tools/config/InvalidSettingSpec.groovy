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
import spock.lang.Unroll

/**
 * A value of a setting that cannot be converted fails the startup with the key and the value. It never leaves the setting
 * at its default, or unset, without a word. The values that a setter without {@code null} cannot take, such as a number of
 * {@code protection.max-depth}, fail where the bean is created and have their own specs.
 */
class InvalidSettingSpec extends Specification {

    static final String PREFIX = 'micronaut.graphql.tools.'

    private static ApplicationContext run(Map<String, Object> properties) {
        ApplicationContext.run([(PREFIX + 'eager-init'): false] + properties)
    }

    @Unroll
    void "#key: #value fails the startup and names both"() {
        when:
        run([(PREFIX + key): value]).close()

        then:
        def e = thrown(Exception)
        e.message.contains(PREFIX + key)
        e.message.contains(value)

        where:
        key                                                       | value
        'execution.timeout'                                       | 'abc'
        'execution.timeout'                                       | '10'
        'execution.field-timeout'                                 | 'soon'
        'execution.field-timeouts.[Query.a]'                      | 'abc'
        'schema.max-tokens'                                       | 'many'
        'strict'                                                  | 'yse'
        'eager-init'                                              | 'flase'
        'errors.details'                                          | 'ture'
        'protection.introspection'                                | 'flase'
        'protection.max-depth-observe-only'                       | 'ture'
        'execution.shared-data-loaders.userLoader.max-size'       | 'lots'
        'execution.shared-data-loaders.userLoader.time-to-live'   | 'forever'
        'execution.shared-data-loaders.userLoader.allow-context'  | 'ture'
        'security.enabled'                                        | 'ture'
        'security.enabled'                                        | 'TRUE'
        'upload.enabled'                                          | 'flase'
        'graphql-ws.ping-interval'                                | 'abc'
        'http.get.enabled'                                        | 'ture'
        'http.execution-timeout-status'                           | 'GATEWAY_TIMEOUT'
    }

    @Unroll
    void "#key: '#value' starts, as it did before"() {
        when:
        def context = run([(PREFIX + key): value])

        then:
        context.running

        cleanup:
        context?.close()

        where:
        key                                  | value
        'execution.timeout'                  | ''
        'execution.timeout'                  | '${NO_SUCH_VARIABLE_OF_THE_SPEC:}'
        'execution.timeout'                  | '10s'
        'execution.field-timeouts.[Query.a]' | ''
        'execution.field-timeouts.[Query.a]' | '2s'
        'schema.max-tokens'                  | ''
        'schema.max-tokens'                  | '5000'
        'strict'                             | ''
        'strict'                             | 'off'
        'strict'                             | 'TRUE'
        'errors.details'                     | 'yes'
        'precedence'                         | 'resolver-first'
        'security.enabled'                   | 'false'
        'security.enabled'                   | ''
        'upload.enabled'                     | 'true'
    }

    void "a switch of the legacy Apollo endpoint with another word than true or false fails the startup"() {
        when:
        ApplicationContext.run([(PREFIX + 'eager-init'): false, 'graphql.graphql-apollo-ws.keep-alive-enabled': 'ture']).close()

        then:
        def e = thrown(Exception)
        e.message.contains('graphql.graphql-apollo-ws.keep-alive-enabled')
        e.message.contains('ture')
    }

    void "a duration of the legacy Apollo endpoint that cannot be converted fails the startup"() {
        when:
        ApplicationContext.run([(PREFIX + 'eager-init'): false, 'graphql.graphql-apollo-ws.keep-alive-interval': 'soon']).close()

        then:
        def e = thrown(Exception)
        e.message.contains('graphql.graphql-apollo-ws.keep-alive-interval')
        e.message.contains('soon')
    }

    void "a value given as a number or a boolean is accepted"() {
        when:
        def context = run([(PREFIX + 'schema.max-tokens'): 5000, (PREFIX + 'strict'): false])

        then:
        !context.getBean(GraphQLToolsConfiguration).strict

        cleanup:
        context?.close()
    }

    void "one start names every setting that cannot be converted"() {
        when:
        run([(PREFIX + 'execution.timeout'): 'abc', (PREFIX + 'strict'): 'yse']).close()

        then:
        def e = thrown(Exception)
        e.message.contains(PREFIX + 'execution.timeout')
        e.message.contains(PREFIX + 'strict')
    }
}
