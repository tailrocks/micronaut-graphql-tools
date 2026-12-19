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

import graphql.ExecutionResult
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import reactor.core.publisher.Mono
import spock.util.concurrent.PollingConditions

import java.util.concurrent.CompletableFuture

/** The meters of the cache that executions share for a batch loader. */
class SharedCacheMetricsSpec extends AbstractMicrometerSpec {

    static final String SPEC = 'MicrometerSharedCache'
    static final String PREFIX = 'micronaut.graphql.tools.execution.shared-data-loaders.shared-lengths.'

    void setup() {
        MicrometerFixtures.GATE = CompletableFuture.completedFuture(null)
        MicrometerFixtures.SHARED_BATCHES.set(0)
        MicrometerFixtures.CountingListener.MISSES.set(0)
    }

    void cleanup() {
        MicrometerFixtures.GATE.complete(null)
    }

    private static Map shared(Map more = [:]) {
        [(PREFIX + 'scope'): 'global', (PREFIX + 'max-size'): 100] + more.collectEntries { k, v -> [(PREFIX + k): v] }
    }

    private static final String WIDTHS = 'micronaut.graphql.tools.execution.shared-data-loaders.shared-widths.'

    private double lookups(String result, String loader = 'sharedLengths') {
        meters.find('graphql.dataloader.cache.lookups').tags('loader', loader, 'result', result).counter()?.count() ?: 0d
    }

    private double evictions(String cause, String loader = 'sharedLengths') {
        meters.find('graphql.dataloader.cache.evictions').tags('loader', loader, 'cause', cause).counter()?.count() ?: 0d
    }

    private ExecutionResult load(String... keys) {
        loadFrom('sharedLengths', keys)
    }

    private ExecutionResult loadFrom(String loader, String... keys) {
        run("query { shared(loader: \"$loader\", keys: [${keys.collect { '"' + it + '"' }.join(', ')}]) }")
    }

    private CompletableFuture<ExecutionResult> loadAsync(String key) {
        Mono.from(context.getBean(GraphQLInvocation).invoke(new GraphQLInvocationData("query { shared(keys: [\"$key\"]) }", null, [:]), null, null)).toFuture()
    }

    void "misses and then hits are counted by the keys of each lookup"() {
        given:
        start(SPEC, shared())

        when:
        def first = load('a', 'bb')
        def second = load('a', 'bb', 'ccc')

        then:
        first.data == [shared: [1, 2]]
        second.data == [shared: [1, 2, 3]]
        lookups('miss') == 3d
        lookups('hit') == 2d
        lookups('join') == 0d
    }

    void "a lookup that has no keys of a kind adds no increment for it"() {
        given:
        start(SPEC, shared())

        when:
        load('a')

        then:
        meters.find('graphql.dataloader.cache.lookups').tags('loader', 'sharedLengths', 'result', 'miss').counter().count() == 1d
        lookups('hit') == 0d
        lookups('join') == 0d
        meters.find('graphql.dataloader.cache.evictions').counters().every { it.count() == 0d }
    }

    void "a key that another execution is loading is a join"() {
        given:
        start(SPEC, shared())
        MicrometerFixtures.GATE = new CompletableFuture<>()

        when:
        def first = loadAsync('j')
        new PollingConditions(timeout: 10).eventually { assert MicrometerFixtures.SHARED_BATCHES.get() == 1 }
        def second = loadAsync('j')
        new PollingConditions(timeout: 10).eventually { assert lookups('join') == 1d }
        MicrometerFixtures.GATE.complete(null)

        then:
        first.get().data == [shared: [1]]
        second.get().data == [shared: [1]]
        MicrometerFixtures.SHARED_BATCHES.get() == 1
        lookups('miss') == 1d
        lookups('hit') == 0d
    }

    void "entries over the maximum size count as size evictions"() {
        given:
        start(SPEC, shared('max-size': 2))

        when:
        load('a', 'bb', 'ccc')

        then:
        evictions('size') == 1d
        evictions('expired') == 0d
    }

    void "entries past their time to live count as expired evictions"() {
        given:
        start(SPEC, shared('time-to-live': '100ms'))

        when:
        load('a')
        Thread.sleep(400)
        load('a')

        then:
        evictions('expired') == 1d
        evictions('size') == 0d
        lookups('miss') == 2d
        lookups('hit') == 0d
    }

    void "the meters of a loader are separate from the meters of another loader"() {
        given:
        start(SPEC, shared() << [(WIDTHS + 'scope'): 'global', (WIDTHS + 'max-size'): 100])

        when:
        load('a', 'bb')
        loadFrom('sharedWidths', 'a')
        loadFrom('sharedWidths', 'a')

        then:
        lookups('miss', 'sharedLengths') == 2d
        lookups('hit', 'sharedLengths') == 0d
        lookups('miss', 'sharedWidths') == 1d
        lookups('hit', 'sharedWidths') == 1d
    }

    void "a loader whose entry has value-cache reports lookups and no evictions"() {
        given:
        start(SPEC, [(WIDTHS + 'scope'): 'global', (WIDTHS + 'value-cache'): true])

        when:
        def first = loadFrom('sharedWidths', 'a', 'bb')
        def second = loadFrom('sharedWidths', 'a')

        then:
        first.data == [shared: [10, 20]]
        second.data == [shared: [10]]
        lookups('miss', 'sharedWidths') == 2d
        lookups('hit', 'sharedWidths') == 1d
        evictions('size', 'sharedWidths') == 0d
        evictions('expired', 'sharedWidths') == 0d
    }

    void "the key of the cache meters turns them off and the listener is not created"() {
        given:
        start(SPEC, shared() << ['micronaut.metrics.binders.graphql.shared-cache.enabled': false])

        when:
        def result = load('a')

        then:
        result.data == [shared: [1]]
        !hasBean('MicrometerSharedLoaderListener')
        meters.meters.findAll { it.id.name.startsWith('graphql.dataloader.cache') }.isEmpty()
    }

    void "the key of all GraphQL metrics turns the cache meters off too"() {
        given:
        start(SPEC, shared() << ['micronaut.metrics.binders.graphql.enabled': false])

        when:
        load('a')

        then:
        !hasBean('MicrometerSharedLoaderListener')
        meters.meters.findAll { it.id.name.startsWith('graphql.dataloader.cache') }.isEmpty()
    }

    void "the listener exists by default and an application without a shared loader gets no cache meter"() {
        given:
        start(SPEC)

        when:
        def result = run('query Loaded { loaded }')

        then:
        result.data == [loaded: 'title-a']
        hasBean('MicrometerSharedLoaderListener')
        meters.meters.findAll { it.id.name.startsWith('graphql.dataloader.cache') }.isEmpty()
    }

    void "without a MeterRegistry bean there is no listener"() {
        given:
        start(SPEC, shared(), false)

        expect:
        !hasBean('MicrometerSharedLoaderListener')
        load('a').data == [shared: [1]]
    }

    void "an application listener still receives the lookups next to the module's listener"() {
        given:
        start('MicrometerSharedCacheCustomListener', shared())

        when:
        load('a', 'bb')

        then:
        MicrometerFixtures.CountingListener.MISSES.get() == 2
        lookups('miss') == 2d
    }

}
