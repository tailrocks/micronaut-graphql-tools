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
package io.micronaut.graphql.tools.micrometer.internal

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome
import io.micronaut.graphql.tools.micrometer.GraphQLMetrics
import spock.lang.Specification

class MicrometerClientObserverSpec extends Specification {

    void "a client call timer has operation type and outcome tags"() {
        given:
        def registry = new SimpleMeterRegistry()
        def observer = new MicrometerClientObserver(registry, new GraphQLMetricsConfiguration())
        def token = observer.start('Lookup', OperationType.MUTATION)

        when:
        observer.end(token, 'Lookup', OperationType.MUTATION, GraphQLClientOutcome.SUCCESS)

        then:
        def timer = registry.find(GraphQLMetrics.CLIENT_REQUEST_TIMER)
                .tags(GraphQLMetrics.OPERATION_TAG, 'Lookup', GraphQLMetrics.OPERATION_TYPE_TAG, 'mutation', GraphQLMetrics.OUTCOME_TAG, GraphQLMetrics.SUCCESS)
                .timer()
        timer != null
        timer.count() == 1
    }

    void "a GraphQL response error and anonymous call use bounded error tags"() {
        given:
        def registry = new SimpleMeterRegistry()
        def configuration = new GraphQLMetricsConfiguration()
        configuration.setMaxOperations(1)
        def observer = new MicrometerClientObserver(registry, configuration)
        def first = observer.start('First', OperationType.QUERY)
        def second = observer.start('Second', OperationType.QUERY)
        def anonymous = observer.start(null, OperationType.QUERY)

        when:
        observer.end(first, 'First', OperationType.QUERY, GraphQLClientOutcome.SUCCESS)
        observer.end(second, 'Second', OperationType.QUERY, GraphQLClientOutcome.ERROR)
        observer.end(anonymous, null, OperationType.QUERY, GraphQLClientOutcome.ERROR)

        then:
        registry.find(GraphQLMetrics.CLIENT_REQUEST_TIMER)
                .tags(GraphQLMetrics.OPERATION_TAG, 'First', GraphQLMetrics.OPERATION_TYPE_TAG, 'query', GraphQLMetrics.OUTCOME_TAG, GraphQLMetrics.SUCCESS)
                .timer().count() == 1
        registry.find(GraphQLMetrics.CLIENT_REQUEST_TIMER)
                .tags(GraphQLMetrics.OPERATION_TAG, GraphQLMetrics.OTHER_OPERATION, GraphQLMetrics.OPERATION_TYPE_TAG, 'query',
                        GraphQLMetrics.OUTCOME_TAG, GraphQLMetrics.ERROR).timer().count() == 1
        registry.find(GraphQLMetrics.CLIENT_REQUEST_TIMER)
                .tags(GraphQLMetrics.OPERATION_TAG, GraphQLMetrics.ANONYMOUS_OPERATION, GraphQLMetrics.OPERATION_TYPE_TAG, 'query',
                        GraphQLMetrics.OUTCOME_TAG, GraphQLMetrics.ERROR).timer().count() == 1
    }
}
