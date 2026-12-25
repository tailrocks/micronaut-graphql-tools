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
package io.micronaut.graphql.tools.micrometer

import io.micronaut.context.ApplicationContext
import spock.lang.Specification

/** A setting of the metrics that cannot be converted fails the startup with the key and the value. */
class InvalidMetricsSettingSpec extends Specification {

    void "a switch of the metrics with another word than true or false fails the startup"() {
        when:
        ApplicationContext.run(['micronaut.graphql.tools.eager-init': false, 'micronaut.metrics.binders.graphql.enabled': 'ture']).close()

        then:
        def e = thrown(Exception)
        e.message.contains('micronaut.metrics.binders.graphql.enabled')
        e.message.contains('ture')
    }
}
