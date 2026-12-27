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
package io.micronaut.graphql.tools.internal.execution.shared

import groovy.transform.CompileStatic
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener
import org.dataloader.Try
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** The shared cache of one batch loader: hits, joins of loads in progress, the size and time bounds, and every way a load can end. */
class LruSharedLoaderStoreSpec extends Specification {

    static class Counts implements GraphQLSharedLoaderListener {
        final AtomicInteger hits = new AtomicInteger()
        final AtomicInteger coalesced = new AtomicInteger()
        final AtomicInteger misses = new AtomicInteger()
        final AtomicInteger evicted = new AtomicInteger()
        final AtomicInteger expired = new AtomicInteger()

        @Override
        void lookup(String loader, int h, int c, int m) {
            hits.addAndGet(h)
            coalesced.addAndGet(c)
            misses.addAndGet(m)
        }

        @Override
        void evicted(String loader, int count) {
            evicted.addAndGet(count)
        }

        @Override
        void expired(String loader, int count) {
            expired.addAndGet(count)
        }
    }

    /** A result whose conversion of the value of {@code y} fails, as a lazily computed view can. */
    @CompileStatic
    static class ThrowingMap extends HashMap<String, String> {
        final Throwable failure

        ThrowingMap(Throwable failure) {
            this.failure = failure
        }

        @Override
        String get(Object key) {
            if (key == 'y') {
                throw failure
            }
            'V'
        }
    }

    AtomicLong now = new AtomicLong(1_000)
    Counts counts = new Counts()
    List<List<String>> calls = Collections.synchronizedList([])

    LruSharedLoaderStore<String, String> store(int maxSize, Duration ttl = null) {
        new LruSharedLoaderStore<String, String>('names', maxSize, ttl, { now.get() }, [counts])
    }

    /** a loader that answers at once with upper-case values */
    def immediate = { List<String> keys ->
        calls.add(new ArrayList<>(keys))
        CompletableFuture.completedFuture(keys.collectEntries { [(it): it.toUpperCase()] })
    }

    static <T> T await(CompletionStage<T> stage) {
        stage.toCompletableFuture().get(10, TimeUnit.SECONDS)
    }

    def "a second call is answered from the cache and never reaches the loader"() {
        given:
        def store = store(10)

        when:
        def first = await(store.resolve(['a', 'b'], immediate))
        def second = await(store.resolve(['b', 'a'], immediate))
        def third = await(store.resolve(['b', 'c'], immediate))

        then:
        first == [a: 'A', b: 'B']
        second == [a: 'A', b: 'B']
        third == [b: 'B', c: 'C']
        calls == [['a', 'b'], ['c']]
        counts.hits.get() == 3
        counts.misses.get() == 3
        store.size() == 3
        store.inFlightSize() == 0
    }

    def "a key that occurs twice in one call is loaded once and does not join the entry the same call owns"() {
        given:
        def store = store(10)

        when:
        def result = await(store.resolve(['a', 'a', 'b', 'a'], immediate))

        then:
        result == [a: 'A', b: 'B']
        calls == [['a', 'b']]
        counts.coalesced.get() == 0
        counts.misses.get() == 2
    }

    def "a call that only has hits completes at once"() {
        given:
        def store = store(10)
        await(store.resolve(['a'], immediate))

        expect:
        store.resolve(['a'], { throw new AssertionError('no load expected') }).toCompletableFuture().isDone()
    }

    def "the size bound evicts the least recently used value"() {
        given:
        def store = store(2)

        when:
        await(store.resolve(['a'], immediate))
        await(store.resolve(['b'], immediate))
        await(store.resolve(['a'], immediate))
        await(store.resolve(['c'], immediate))
        calls.clear()
        await(store.resolve(['a', 'b'], immediate))

        then: 'b was the least recently used, so a stays and b reloads'
        calls == [['b']]
        store.size() == 2
        counts.evicted.get() >= 1
    }

    def "loads in progress live in a separate map and never count against the size"() {
        given:
        def store = store(2)
        def pending = (1..5).collect { new CompletableFuture<Map<String, String>>() }

        when:
        def results = (1..5).collect { i -> store.resolve(["k" + i], { pending[i - 1] }) }

        then:
        store.size() == 0
        store.inFlightSize() == 5

        when:
        (1..5).each { i -> pending[i - 1].complete([("k" + i): ("v" + i)]) }
        results.each { await(it) }

        then:
        store.size() == 2
        store.inFlightSize() == 0
        counts.evicted.get() == 3
    }

    def "the time to live is counted from the completion of the load, not from its start"() {
        given:
        def store = store(10, Duration.ofNanos(5_000))
        def pending = new CompletableFuture<Map<String, String>>()
        def result = store.resolve(['a'], { pending })

        when: 'the load takes longer than the time to live'
        now.addAndGet(20_000)
        pending.complete([a: 'A'])
        await(result)
        calls.clear()
        await(store.resolve(['a'], immediate))

        then: 'the value is still fresh right after the load completed'
        calls.isEmpty()

        when:
        now.addAndGet(4_999)
        await(store.resolve(['a'], immediate))

        then:
        calls.isEmpty()

        when:
        now.addAndGet(1)
        await(store.resolve(['a'], immediate))

        then:
        calls == [['a']]
        counts.expired.get() == 1
    }

    def "a failed load is not cached and fails the calls that joined it"() {
        given:
        def store = store(10)
        def pending = new CompletableFuture<Map<String, String>>()
        def owner = store.resolve(['a'], { pending })
        def joiner = store.resolve(['a'], { throw new AssertionError('the joiner never loads') })

        when:
        pending.completeExceptionally(new IllegalStateException('boom'))
        await(owner)

        then:
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause.message == 'boom'
        store.inFlightSize() == 0
        store.size() == 0

        when:
        await(joiner)

        then:
        def j = thrown(java.util.concurrent.ExecutionException)
        j.cause.message == 'boom'

        when:
        def again = await(store.resolve(['a'], immediate))

        then:
        again == [a: 'A']
        counts.coalesced.get() == 1
    }

    def "a loader that throws, returns no stage or completes with null releases every owned entry"() {
        given:
        def store = store(10)

        when:
        await(store.resolve(['a', 'b'], loader))

        then:
        thrown(Exception)
        store.inFlightSize() == 0
        store.size() == 0

        where:
        loader << [
                { List<String> keys -> throw new IllegalStateException('sync') },
                { List<String> keys -> null },
                { List<String> keys -> CompletableFuture.completedFuture(null) },
        ]
    }

    def "a value that stands for the failure of its key is handed on and not cached: #failure.class.simpleName"() {
        given:
        def store = store(10)
        def loader = { List<String> keys ->
            calls.add(new ArrayList<>(keys))
            CompletableFuture.completedFuture(keys.collectEntries { [(it): it == 'bad' && calls.size() == 1 ? failure : it.toUpperCase()] })
        }

        when:
        def first = await(store.resolve(['good', 'bad'], loader))
        def second = await(store.resolve(['good', 'bad'], loader))
        def third = await(store.resolve(['good', 'bad'], loader))

        then:
        first.good == 'GOOD'
        first.bad.is(failure)
        second == [good: 'GOOD', bad: 'BAD']
        third == second
        calls == [['good', 'bad'], ['bad']]
        store.inFlightSize() == 0

        where:
        failure << [new IllegalStateException('down'), Try.failed(new IllegalStateException('down'))]
    }

    def "a result map that throws #thrown.class.simpleName fails the load for every caller and leaves nothing behind"() {
        given:
        def store = store(10)
        def gate = new CompletableFuture<Map<String, String>>()
        def map = new ThrowingMap(thrown)
        def first = store.resolve(['x', 'y', 'z'], { List<String> keys -> gate })
        def joined = store.resolve(['z'], immediate)

        when:
        gate.complete(map)

        then:
        [first, joined].each { call ->
            try {
                await(call)
                assert false: 'the load must fail'
            } catch (ExecutionException e) {
                assert e.cause.is(thrown)
            }
        }
        store.inFlightSize() == 0
        store.size() == 0

        and:
        await(store.resolve(['x', 'y', 'z'], immediate)) == [x: 'X', y: 'Y', z: 'Z']

        where:
        thrown << [new IllegalStateException('lazy'), new AssertionError((Object) 'lazy')]
    }

    def "a missing key and a null value complete the entry with null and are not cached"() {
        given:
        def store = store(10)

        when:
        def result = await(store.resolve(['a', 'b'], { keys -> CompletableFuture.completedFuture([a: 'A'] as Map) }))

        then:
        result.a == 'A'
        result.containsKey('b')
        result.b == null
        store.size() == 1
        store.inFlightSize() == 0
    }

    def "concurrent calls for one key share one load"() {
        given:
        def store = store(10)
        def loads = new AtomicInteger()
        def pending = new CompletableFuture<Map<String, String>>()
        def pool = Executors.newFixedThreadPool(8)
        def started = new CountDownLatch(8)
        def go = new CountDownLatch(1)

        when:
        def futures = (1..8).collect {
            pool.submit({
                started.countDown()
                go.await()
                store.resolve(['same'], { loads.incrementAndGet(); pending }).toCompletableFuture()
            } as java.util.concurrent.Callable<CompletableFuture<Map<String, String>>>)
        }
        started.await(10, TimeUnit.SECONDS)
        go.countDown()
        def stages = futures.collect { it.get(10, TimeUnit.SECONDS) }
        pending.complete([same: 'SAME'])

        then:
        stages.every { await(it) == [same: 'SAME'] }
        loads.get() == 1
        counts.misses.get() == 1
        counts.coalesced.get() == 7

        cleanup:
        pool.shutdownNow()
    }

    def "cancelling a joiner does not cancel the load or the other joiners"() {
        given:
        def store = store(10)
        def pending = new CompletableFuture<Map<String, String>>()
        def owner = store.resolve(['a'], { pending })
        def cancelled = store.resolve(['a'], immediate)
        def other = store.resolve(['a'], immediate)

        when:
        cancelled.toCompletableFuture().cancel(true)
        pending.complete([a: 'A'])

        then:
        await(owner) == [a: 'A']
        await(other) == [a: 'A']
        store.size() == 1
    }

    def "an invalidation during a load stores nothing and the next call starts its own load"() {
        given:
        def store = store(10)
        def pending = new CompletableFuture<Map<String, String>>()
        def owner = store.resolve(['a'], { pending })
        def joiner = store.resolve(['a'], immediate)

        when:
        store.invalidate('a')
        def fresh = new CompletableFuture<Map<String, String>>()
        def second = store.resolve(['a'], { fresh })
        pending.complete([a: 'old'])

        then: 'the calls that joined before the invalidation still get the old value'
        await(owner) == [a: 'old']
        await(joiner) == [a: 'old']
        store.size() == 0
        store.inFlightSize() == 1

        when:
        fresh.complete([a: 'new'])

        then:
        await(second) == [a: 'new']
        await(store.resolve(['a'], immediate)) == [a: 'new']
    }

    def "invalidateAll drops values and loads in progress"() {
        given:
        def store = store(10)
        await(store.resolve(['a'], immediate))
        store.resolve(['b'], { new CompletableFuture<Map<String, String>>() })

        when:
        store.invalidateAll()

        then:
        store.size() == 0
        store.inFlightSize() == 0
    }

    def "invalidateMatching drops the values and the loads in progress of the matching keys only"() {
        given:
        def store = new LruSharedLoaderStore<Object, String>('names', 10, null, { now.get() }, [counts])
        def load = { Collection keys -> CompletableFuture.completedFuture(keys.collectEntries { [(it): 'v'] }) }
        await(store.resolve(['one:a', 'two:a', 'one:b'], load))
        def pending = new CompletableFuture<Map<Object, String>>()
        def owner = store.resolve(['three:a'], { pending })

        when:
        store.invalidateMatching { it.toString().endsWith(':a') }
        pending.complete(['three:a': 'old'])

        then: 'the call that waited still gets its value, and nothing of it is stored'
        await(owner) == ['three:a': 'old']
        store.size() == 1
        store.inFlightSize() == 0
        await(store.resolve(['one:b'], { throw new AssertionError('must be cached') })) == ['one:b': 'v']
    }

    def "concurrent loads and invalidations from several threads neither deadlock nor lose an answer, and an invalidated key loads again"() {
        given:
        def store = new LruSharedLoaderStore<String, String>('names', 50, null, { now.get() }, [counts])
        def generation = new AtomicInteger()
        def pool = Executors.newFixedThreadPool(8)
        def failures = Collections.synchronizedList([])

        when:
        def futures = (0..<8).collect { t ->
            pool.submit {
                def random = new Random(t)
                for (int i = 0; i < 500; i++) {
                    def key = 'k' + random.nextInt(5)
                    if (random.nextInt(3) == 0) {
                        store.invalidateMatching { it == key }
                    } else {
                        def seen = generation.incrementAndGet()
                        def result = await(store.resolve([key], { keys ->
                            CompletableFuture.completedFuture(keys.collectEntries { [(it): 'g' + seen] })
                        }))
                        if (result[key] == null) {
                            failures << key
                        }
                    }
                }
            }
        }
        futures*.get(60, TimeUnit.SECONDS)
        store.invalidateAll()
        def after = await(store.resolve(['k0'], { keys -> CompletableFuture.completedFuture([k0: 'fresh']) }))

        then: 'no deadlock, no lost answer, and an invalidated key loads again'
        failures.isEmpty()
        after == [k0: 'fresh']
        store.inFlightSize() == 0

        cleanup:
        pool.shutdownNow()
    }

    def "a listener that throws never fails a load"() {
        given:
        def faulty = new GraphQLSharedLoaderListener() {
            @Override
            void lookup(String loader, int hits, int coalesced, int misses) {
                throw new IllegalStateException('listener')
            }
        }
        def store = new LruSharedLoaderStore<String, String>('names', 2, null, { now.get() }, [faulty])

        expect:
        await(store.resolve(['a'], immediate)) == [a: 'A']
    }

    def "a size below one is rejected"() {
        when:
        store(0)

        then:
        thrown(IllegalArgumentException)
    }
}
