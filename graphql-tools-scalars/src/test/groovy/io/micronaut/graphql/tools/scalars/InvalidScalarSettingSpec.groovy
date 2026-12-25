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

import io.micronaut.context.ApplicationContext
import spock.lang.Specification
import spock.lang.Unroll

/** A setting of the scalars that cannot be converted fails the startup with the key and the value. */
class InvalidScalarSettingSpec extends Specification {

    @Unroll
    void "#key: #value fails the startup and names both"() {
        when:
        ApplicationContext.run(['micronaut.graphql.tools.eager-init': false, (key): value]).close()

        then:
        def e = thrown(Exception)
        e.message.contains(key)
        e.message.contains(value)

        where:
        key                                                     | value
        'micronaut.graphql.tools.scalars.enabled'               | 'ture'
        'micronaut.graphql.tools.scalars.zone-conversion-enabled' | 'flase'
        'micronaut.graphql.tools.scalars.zone'                  | 'Nowhere/X'
    }
}
