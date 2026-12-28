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

import io.micronaut.inject.qualifiers.Qualifiers
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import io.micrometer.core.instrument.Meter
import io.micrometer.core.instrument.config.MeterFilter

class MetricsSpec extends AbstractMicrometerSpec {

    void "a timer exists for the request, tagged by operation name and outcome"() {
        given:
        start('MicrometerMetrics')

        when:
        def result = run('query Hello { hello }', 'Hello')

        then:
        result.errors.isEmpty()
        def timer = meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Hello', 'outcome', 'success').timer()
        timer != null
        timer.count() == 1
    }

    void "the operation name comes from the document when the request names none"() {
        given:
        start('MicrometerMetrics')

        when:
        run('query FromDocument { hello }')
        run('{ hello }')

        then:
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'FromDocument').timer().count() == 1
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'anonymous').timer().count() == 1
    }

    void "a result with an error is recorded with the error outcome"() {
        given:
        start('MicrometerMetrics')

        when:
        def result = run('query Broken { broken }')

        then:
        !result.errors.isEmpty()
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Broken', 'outcome', 'error').timer().count() == 1
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('outcome', 'success').timer() == null
    }

    void "a request that the executor rejects #path is recorded with the error outcome"() {
        given:
        start('MicrometerMetrics', ['micronaut.graphql.tools.execution.executor': 'metrics-rejecting'] + config)

        when:
        def result = run('query Refused { hello }', 'Refused')

        then:
        result.errors*.extensions*.code == ['EXECUTION_REJECTED']
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Refused', 'outcome', 'error').timer().count() == 1

        where:
        path                 | config
        'before it starts'   | [:]
        'after a customizer' | [(MicrometerFixtures.CUSTOMIZER): true]
    }

    void "a request that fails validation is recorded with the error outcome"() {
        given:
        start('MicrometerMetrics')

        when:
        def result = run('query Invalid { nothing }')

        then:
        !result.errors.isEmpty()
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'anonymous', 'outcome', 'error').timer().count() == 1
    }

    void "the cardinality cap holds: names beyond it share one value"() {
        given:
        start('MicrometerMetrics', ['micronaut.metrics.binders.graphql.max-operations': 3])

        when:
        (1..20).each { run("query Op$it { hello }") }
        run('query Op1 { hello }')

        then: 'three names, and the rest in other'
        def operations = meters.find(GraphQLMetrics.REQUEST_TIMER).timers()*.id*.getTag('operation') as Set
        operations == ['Op1', 'Op2', 'Op3', 'other'] as Set
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Op1').timers()*.count().sum() == 2
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'other').timers()*.count().sum() == 17
    }

    void "an operation name of more than 256 characters is tagged other and takes no place under the cap"() {
        given:
        start('MicrometerMetrics', ['micronaut.metrics.binders.graphql.max-operations': 1])

        when: 'a request that does not parse, so that only the request names the operation'
        run('query {', 'n' * 257)

        then:
        meters.find(GraphQLMetrics.REQUEST_TIMER).timers()*.id*.getTag('operation') == ['other']

        when:
        run('query {', 'n' * 256)

        then:
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'n' * 256).timer().count() == 1
    }

    void "an operation that execution.timeout ends while its resolver #kind is recorded once, as an error, at the timeout"() {
        given:
        MicrometerFixtures.Query.release = new CountDownLatch(1)
        MicrometerFixtures.Query.returned = new CountDownLatch(1)
        start('MicrometerMetrics', ['micronaut.graphql.tools.execution.executor': 'io', 'micronaut.graphql.tools.execution.timeout': '300ms'])

        when:
        def result = run("query Slow { $field }", 'Slow')

        then: 'the resolver is still held or pending, and the request is recorded'
        result.errors*.extensions*.code == ['EXECUTION_TIMEOUT']
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Slow', 'outcome', 'error').timer()?.count() == 1

        when: 'the resolver returns afterwards'
        MicrometerFixtures.Query.release.countDown()
        if (field == 'held') {
            assert MicrometerFixtures.Query.returned.await(10, TimeUnit.SECONDS)
            sleep(500)
        }

        then: 'nothing is recorded again'
        meters.find(GraphQLMetrics.REQUEST_TIMER).timers()*.count().sum() == 1

        where:
        field     | kind
        'held'    | 'blocks'
        'pending' | 'returns a future'
    }

    void "an operation whose resolver runs another one with a copy of its context is recorded too, with a timeout"() {
        given:
        start('MicrometerMetrics', ['micronaut.graphql.tools.execution.timeout': '10s'])

        when:
        def result = run('query Outer { nested }', 'Outer')

        then:
        result.data == [nested: 'ran']
        ['Outer', 'Inner'].collect { meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', it).timers()*.count().sum() ?: 0 } == [1, 1]
    }

    void "an operation that execution.timeout ends while it waits for a thread is recorded once, as an error"() {
        given: 'the only thread of the executor is taken'
        start('MicrometerMetrics', ['micronaut.executors.one.type': 'fixed', 'micronaut.executors.one.n-threads': 1,
                             'micronaut.graphql.tools.execution.executor': 'one', 'micronaut.graphql.tools.execution.timeout': '200ms'])
        def free = new CountDownLatch(1)
        context.getBean(ExecutorService, Qualifiers.byName('one')).execute { free.await(30, TimeUnit.SECONDS) }

        when: 'the thread is free again only after the timeout'
        def answer = CompletableFuture.supplyAsync { run('query Queued { hello }', 'Queued') }
        sleep(600)
        free.countDown()
        def result = answer.get(10, TimeUnit.SECONDS)

        then:
        result.errors*.extensions*.code == ['EXECUTION_TIMEOUT']
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Queued', 'outcome', 'error').timers()*.count() == [1]
        meters.find(GraphQLMetrics.REQUEST_TIMER).timers()*.count().sum() == 1
    }

    void "a registry that refuses the request timer does not change the answer"() {
        given:
        start('MicrometerMetrics')
        meters.config().meterFilter(new MeterFilter() {
            @Override
            Meter.Id map(Meter.Id id) {
                throw new IllegalArgumentException('refused on purpose')
            }
        })

        when:
        def result = run('query Hello { hello }', 'Hello')

        then:
        result.errors.isEmpty()
        result.<Map<String, Object>> getData() == [hello: 'world']
    }

    void "the cap holds under concurrent requests"() {
        given:
        start('MicrometerMetrics', ['micronaut.metrics.binders.graphql.max-operations': 5])

        when:
        def threads = (1..8).collect { t ->
            Thread.start { (1..50).each { run("query T${t}Op$it { hello }") } }
        }
        threads*.join()

        then:
        (meters.find(GraphQLMetrics.REQUEST_TIMER).timers()*.id*.getTag('operation') as Set).size() == 6
    }

    void "a field creates no timer of its own"() {
        given:
        start('MicrometerMetrics')

        when:
        run('query Q { hello book { title } }')

        then:
        meters.meters.findAll { it.id.name.startsWith('graphql.') }*.id*.name as Set == ['graphql.request'] as Set
    }

    void "a failing batch records the error outcome and the exception reaches graphql-java"() {
        given:
        start('MicrometerMetrics', ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def result = run('query BrokenLoaded { brokenLoaded }')

        then:
        result.data.brokenLoaded == null
        result.errors.size() == 1
        result.errors[0].message == 'Internal server error'
        meters.find(GraphQLMetrics.DATA_LOADER_BATCH_DURATION).tags('loader', 'brokenTitles', 'outcome', 'error').timer().count() == 1L
        meters.find(GraphQLMetrics.DATA_LOADER_BATCH_DURATION).tags('loader', 'brokenTitles', 'outcome', 'success').timer().count() == 0L
    }

    void "a batch whose stage completes exceptionally records the error outcome and the exception reaches graphql-java"() {
        given:
        start('MicrometerMetrics', ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def result = run('query FailedLoaded { failedLoaded }')

        then:
        result.data.failedLoaded == null
        result.errors.size() == 1
        result.errors[0].message == 'Internal server error'
        meters.find(GraphQLMetrics.DATA_LOADER_BATCH_DURATION).tags('loader', 'failedTitles', 'outcome', 'error').timer().count() == 1L
        meters.find(GraphQLMetrics.DATA_LOADER_BATCH_DURATION).tags('loader', 'failedTitles', 'outcome', 'success').timer().count() == 0L
    }

    void "DataLoader batches are counted when the statistics are on"() {
        given:
        start('MicrometerMetrics', ['micronaut.graphql.tools.execution.data-loader-statistics': true])

        when:
        def result = run('query Loaded { loaded }')

        then:
        result.data == [loaded: 'title-a']
        meters.find(GraphQLMetrics.DATA_LOADER_BATCHES).tag('loader', 'titles').counter().count() == 1d
        meters.find(GraphQLMetrics.DATA_LOADER_BATCH_KEYS).tag('loader', 'titles').counter().count() == 1d
    }

    void "no DataLoader meter exists when the statistics are off"() {
        given:
        start('MicrometerMetrics')

        when:
        run('query Loaded { loaded }')

        then:
        meters.meters.findAll { it.id.name.startsWith('graphql.dataloader') }.isEmpty()
    }

    void "each DataLoader batch records one duration sample when the timing is on"() {
        given:
        start('MicrometerMetrics', ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def result = run('query Loaded { loaded }')

        then:
        result.data == [loaded: 'title-a']
        def timer = meters.find(GraphQLMetrics.DATA_LOADER_BATCH_DURATION).tag('loader', 'titles').tag('outcome', 'success').timer()
        timer.count() == 1L
        meters.find(GraphQLMetrics.DATA_LOADER_BATCHES).counter() == null
    }

    void "a loader used by a subscription records one duration sample per event batch when the timing is on"() {
        given:
        start('MicrometerMetrics', ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def result = run('subscription Events { events { title } }')
        def events = reactor.core.publisher.Flux.from(result.<org.reactivestreams.Publisher<graphql.ExecutionResult>> getData()).collectList().block()

        then:
        events.size() == 2
        events.every { it.errors.isEmpty() }
        events*.data*.events*.title == [['title-e0'], ['title-e1']]
        meters.find(GraphQLMetrics.DATA_LOADER_BATCH_DURATION).tags('loader', 'titles', 'outcome', 'success').timer().count() == 2L
    }

    void "no DataLoader duration timer exists when the timing is off"() {
        given:
        start('MicrometerMetrics', ['micronaut.graphql.tools.execution.data-loader-statistics': true])

        when:
        run('query Loaded { loaded }')

        then:
        meters.find(GraphQLMetrics.DATA_LOADER_BATCH_DURATION).timer() == null
    }

    void "the binder key turns the metrics off"() {
        given:
        start('MicrometerMetrics', ['micronaut.metrics.binders.graphql.enabled': false])

        when:
        run('query Hello { hello }')

        then:
        !hasBean('MicrometerObserver')
        !hasBean('MicrometerClientObserver')
        meters.meters.collect { it.id.name }.every { !it.startsWith('graphql.') }
    }

    void "the Micronaut metrics switch turns the metrics off"() {
        given:
        start('MicrometerMetrics', [:], false)

        when:
        run('query Hello { hello }')

        then:
        !hasBean('MicrometerObserver')
        !hasBean('MicrometerClientObserver')
        meters.meters.collect { it.id.name }.every { !it.startsWith('graphql.') }
    }

    void "the metrics are on by default, with the cap at 100 operation names"() {
        given:
        start('MicrometerMetrics')

        expect:
        hasBean('MicrometerObserver')
        context.getBean(Class.forName('io.micronaut.graphql.tools.micrometer.internal.GraphQLMetricsConfiguration')).with {
            it.enabled && it.maxOperations == 100
        }
    }

    void "a @Timed resolver has a timer"() {
        given:
        start('MicrometerMetrics')

        when:
        run('query T { timed }')

        then:
        meters.find('resolver.timed').timer().count() == 1
    }

}
