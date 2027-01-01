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

import io.micronaut.graphql.tools.execution.GraphQLProtectionListener

/** {@code metrics.binders.graphql.query-cost.enabled}: depth and complexity of operations, and the refusals of the limits. */
class QueryCostMetricsSpec extends AbstractMicrometerSpec {

    static final String SPEC_NAME = 'MicrometerQueryCostSpec'

    void "the measured depth and complexity are recorded, and a refused operation is counted"() {
        given:
        start(SPEC_NAME, ['micronaut.metrics.binders.graphql.query-cost.enabled': 'yes',
                          'micronaut.graphql.tools.protection.max-depth'        : 10,
                          'micronaut.graphql.tools.protection.max-complexity'   : 2])

        when:
        run('query Fine { hello }')
        run('query Wide { a: hello b: hello c: hello }')

        then:
        meters.get('graphql.query.depth').tag('operation', 'Fine').summary().count() == 1
        meters.get('graphql.query.complexity').tag('operation', 'Fine').summary().totalAmount() == 1
        meters.get('graphql.query.rejected').tags('operation', 'Wide', 'limit', 'complexity').counter().count() == 1
        meters.find('graphql.query.depth').tag('operation', 'Wide').summary() == null
    }

    void "without a limit the operations are measured and recorded too"() {
        given:
        start(SPEC_NAME, ['micronaut.metrics.binders.graphql.query-cost.enabled': 'true'])

        when:
        run('query Fine { hello }')

        then:
        meters.get('graphql.query.depth').tag('operation', 'Fine').summary().count() == 1
        meters.get('graphql.query.complexity').tag('operation', 'Fine').summary().totalAmount() == 1
    }

    void "without the setting there is no listener of the measurement, so the engine measures nothing for it"() {
        given:
        start(SPEC_NAME, ['micronaut.graphql.tools.protection.max-depth': 10])

        when:
        run('query Fine { hello }')

        then:
        context.getBeansOfType(GraphQLProtectionListener).isEmpty()
        meters.find('graphql.query.depth').meters().isEmpty()
    }
}
