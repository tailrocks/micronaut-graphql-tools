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
package io.micronaut.graphql.tools.client.registry

import io.micronaut.context.ApplicationContext
import spock.lang.Specification

/** A switch of a named client that is no switch fails the startup with the key and the value. */
class InvalidClientSettingSpec extends Specification {

    static final String PREFIX = 'micronaut.graphql.tools.client.clients.shop.'

    void "fail-on-error-status with another word than true or false fails the startup"() {
        when:
        ApplicationContext.run([(PREFIX + 'url'): 'http://localhost:1', (PREFIX + 'fail-on-error-status'): 'ture']).close()

        then:
        def e = thrown(Exception)
        e.message.contains(PREFIX + 'fail-on-error-status')
        e.message.contains("'ture'")
    }

    void "a subscription setting that cannot be converted fails the startup, also where no client is declared"() {
        when:
        ApplicationContext.run([('micronaut.graphql.tools.client.subscriptions.' + key): value]).close()

        then:
        def e = thrown(Exception)
        e.message.contains(value)

        where:
        key                      | value
        'connection-ack-timeout' | 'soon'
        'max-pending-results'    | 'many'
    }

    void "a switch word and an empty value start, as before"() {
        when:
        def context = ApplicationContext.run([(PREFIX + 'url'): 'http://localhost:1', (PREFIX + 'fail-on-error-status'): value])

        then:
        context.running

        cleanup:
        context?.close()

        where:
        value << ['true', 'no', '']
    }
}
