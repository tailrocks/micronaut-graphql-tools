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

import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener
import org.dataloader.Try
import org.dataloader.ValueCache
import spock.lang.Specification

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The shared cache of one batch loader whose values live in an application {@code ValueCache}: what it asks of the cache and when,
 * how it joins the loads in progress, and every way a load, a lookup, a store or an invalidation can end.
 */
class ValueCacheSharedLoaderStoreSpec extends Specification {

    /** An application cache that records every call and can be made to fail or to answer late. */
    static class FakeCache implements ValueCache<String, String> {
        final Map<String, String> values = new ConcurrentHashMap<>()
        final List<Map<String, String>> sets = Collections.synchronizedList([])
        final List<String> deletes = Collections.synchronizedList([])
        final AtomicInteger clears = new AtomicInteger()
        final AtomicInteger lookups = new AtomicInteger()
        volatile CompletableFuture<Void> setGate
        volatile CompletableFuture<Void> deleteGate
        volatile Closure<CompletableFuture> lookup
        volatile Throwable setFailure
        volatile Throwable deleteFailure

        @Override
        CompletableFuture<String> get(String key) {
            values[key] == null ? CompletableFuture.<String> failedFuture(new NoSuchElementException(key)) : CompletableFuture.completedFuture(values[key])
        }

        @Override
        CompletableFuture<List<Try<String>>> getValues(List<String> keys) {
            lookups.incrementAndGet()
            if (lookup != null) {
                return lookup.call(keys)
            }
            CompletableFuture.completedFuture(keys.collect { String key ->
                values[key] == null ? Try.<String> failed(new NoSuchElementException(key)) : Try.succeeded(values[key])
            })
        }

        @Override
        CompletableFuture<String> set(String key, String value) {
            values[key] = value
            CompletableFuture.completedFuture(value)
        }

        @Override
        CompletableFuture<List<String>> setValues(List<String> keys, List<String> newValues) {
            Map<String, String> batch = [:]
            keys.eachWithIndex { String key, int i -> batch[key] = newValues[i] }
            sets << batch
            if (setFailure != null) {
                return CompletableFuture.<List<String>> failedFuture(setFailure)
            }
            if (setGate != null) {
                // the values land only when the gate opens, as a slow remote cache would store them
                return setGate.thenApply { values.putAll(batch); newValues }
            }
            values.putAll(batch)
            CompletableFuture.completedFuture(newValues)
        }

        @Override
        CompletableFuture<Void> delete(String key) {
            deletes << key
            if (deleteFailure != null) {
                return CompletableFuture.<Void> failedFuture(deleteFailure)
            }
            if (deleteGate != null) {
                return deleteGate.thenAccept { values.remove(key) }
            }
            values.remove(key)
            CompletableFuture.<Void> completedFuture(null)
        }

        @Override
        CompletableFuture<Void> clear() {
            clears.incrementAndGet()
            if (deleteFailure != null) {
                return CompletableFuture.<Void> failedFuture(deleteFailure)
            }
            values.clear()
            CompletableFuture.<Void> completedFuture(null)
        }
    }

    static class Counts implements GraphQLSharedLoaderListener {
        final AtomicInteger hits = new AtomicInteger()
        final AtomicInteger coalesced = new AtomicInteger()
        final AtomicInteger misses = new AtomicInteger()

        @Override
        void lookup(String loader, int h, int c, int m) {
            hits.addAndGet(h)
            coalesced.addAndGet(c)
            misses.addAndGet(m)
        }
    }

    FakeCache cache = new FakeCache()
    Counts counts = new Counts()
    List<List<String>> calls = Collections.synchronizedList([])
    ValueCacheSharedLoaderStore<String, String> store = new ValueCacheSharedLoaderStore<String, String>('names', cache, [counts])

    /** a loader that answers at once with upper-case values */
    def immediate = { List<String> keys ->
        calls.add(new ArrayList<>(keys))
        CompletableFuture.completedFuture(keys.collectEntries { [(it): it.toUpperCase()] })
    }

    static <T> T await(CompletionStage<T> stage) {
        stage.toCompletableFuture().get(10, TimeUnit.SECONDS)
    }

    private void invalidate(String... keys) {
        store.invalidateKeys(keys.toList() as Set, { it })
    }

    def "a second call is answered from the cache and never reaches the loader"() {
        when:
        def first = await(store.resolve(['a', 'b'], immediate))
        def second = await(store.resolve(['b', 'a'], immediate))
        def third = await(store.resolve(['b', 'c'], immediate))

        then:
        first == [a: 'A', b: 'B']
        second == [a: 'A', b: 'B']
        third == [b: 'B', c: 'C']
        calls == [['a', 'b'], ['c']]
        cache.sets == [[a: 'A', b: 'B'], [c: 'C']]
        counts.hits.get() == 3
        counts.misses.get() == 3
        store.inFlightSize() == 0
    }

    def "the values that the cache already holds are never stored again"() {
        given:
        cache.values['a'] = 'cached'

        when:
        def result = await(store.resolve(['a', 'b'], immediate))

        then:
        result == [a: 'cached', b: 'B']
        calls == [['b']]
        cache.sets == [[b: 'B']]
    }

    def "a key that occurs twice in one call is looked up and loaded once"() {
        when:
        def result = await(store.resolve(['a', 'a', 'b', 'a'], immediate))

        then:
        result == [a: 'A', b: 'B']
        calls == [['a', 'b']]
        cache.lookups.get() == 1
        counts.coalesced.get() == 0
    }

    def "two cold calls for one key join one load, and the loader runs once"() {
        given:
        def release = new CompletableFuture<Map<String, String>>()
        def slow = { List<String> keys -> calls.add(new ArrayList<>(keys)); release }

        when:
        def owner = store.resolve(['a'], slow)
        def joiner = store.resolve(['a'], { throw new AssertionError('a joiner never loads') })

        then:
        !owner.toCompletableFuture().isDone()
        !joiner.toCompletableFuture().isDone()

        when:
        release.complete([a: 'A'])

        then:
        await(owner) == [a: 'A']
        await(joiner) == [a: 'A']
        calls == [['a']]
        counts.coalesced.get() == 1
        cache.sets == [[a: 'A']]
        store.inFlightSize() == 0
    }

    def "the callers complete when the batch returns, and the key stays in flight until the cache has the value"() {
        given:
        cache.setGate = new CompletableFuture<Void>()

        when:
        def first = await(store.resolve(['a'], immediate))
        def between = store.resolve(['a'], { throw new AssertionError('the finished entry is joined, not loaded again') })

        then: 'the caller did not wait for the cache, and a call before the set completed joins the finished entry'
        first == [a: 'A']
        await(between) == [a: 'A']
        cache.sets == [[a: 'A']]
        cache.values.isEmpty()
        store.inFlightSize() == 1

        when:
        cache.setGate.complete(null)

        then:
        store.inFlightSize() == 0
        cache.values == [a: 'A']
        await(store.resolve(['a'], { throw new AssertionError('must be cached') })) == [a: 'A']
    }

    def "a failure, a missing key and a null value are completed and forgotten, and never reach setValues"() {
        when:
        def missing = await(store.resolve(['a', 'b'], { keys -> CompletableFuture.completedFuture([a: 'A'] as Map) }))
        def nulled = await(store.resolve(['c'], { keys -> CompletableFuture.completedFuture([c: null] as Map) }))
        store.resolve(['d'], { keys -> CompletableFuture.<Map<String, String>> failedFuture(new IllegalStateException('boom')) })
                .toCompletableFuture().get(10, TimeUnit.SECONDS)

        then:
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause.message == 'boom'
        missing == [a: 'A', b: null]
        nulled == [c: null]
        cache.sets == [[a: 'A']]
        store.inFlightSize() == 0
    }

    def "a joiner of a failing load gets its failure, and the next call loads again"() {
        given:
        def release = new CompletableFuture<Map<String, String>>()
        def owner = store.resolve(['a'], { release })
        def joiner = store.resolve(['a'], { throw new AssertionError('a joiner never loads') })

        when:
        release.completeExceptionally(new IllegalStateException('boom'))
        joiner.toCompletableFuture().get(10, TimeUnit.SECONDS)

        then:
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause.message == 'boom'
        owner.toCompletableFuture().isCompletedExceptionally()
        cache.sets.isEmpty()
        await(store.resolve(['a'], immediate)) == [a: 'A']
    }

    def "a loader that throws, or returns null, fails the call and leaves nothing in flight"() {
        when:
        store.resolve(['a'], { throw new IllegalStateException('sync') }).toCompletableFuture().get(10, TimeUnit.SECONDS)

        then:
        def thrownSync = thrown(java.util.concurrent.ExecutionException)
        thrownSync.cause.message == 'sync'
        store.inFlightSize() == 0

        when:
        store.resolve(['b'], { null }).toCompletableFuture().get(10, TimeUnit.SECONDS)

        then:
        def thrownNull = thrown(java.util.concurrent.ExecutionException)
        thrownNull.cause.message.contains('returned null')
        store.inFlightSize() == 0
    }

    def "a lookup that #label is a miss, and the load still runs"() {
        given:
        cache.lookup = lookup

        when:
        def result = await(store.resolve(['a', 'b'], immediate))

        then:
        result == [a: 'A', b: 'B']
        calls == [['a', 'b']]
        counts.misses.get() == 2
        store.inFlightSize() == 0

        where:
        label                                   | lookup
        'fails'                                 | { keys -> CompletableFuture.failedFuture(new IllegalStateException('cache down')) }
        'throws ValueCachingNotSupported'       | { keys -> throw new ValueCache.ValueCachingNotSupported() }
        'fails with ValueCachingNotSupported'   | { keys -> CompletableFuture.failedFuture(new ValueCache.ValueCachingNotSupported()) }
        'returns no future'                     | { keys -> null }
        'answers no list'                       | { keys -> CompletableFuture.completedFuture(null) }
        'answers fewer entries than keys'       | { keys -> CompletableFuture.completedFuture([Try.succeeded('only one')]) }
        'answers null and failed entries'       | { keys -> CompletableFuture.completedFuture([Try.succeeded(null), Try.failed(new NoSuchElementException())]) }
    }

    def "a store that fails with #failure.class.simpleName does not fail the load, and the next call loads again"() {
        given:
        cache.setFailure = failure

        when:
        def first = await(store.resolve(['a'], immediate))
        def second = await(store.resolve(['a'], immediate))

        then:
        first == [a: 'A']
        second == [a: 'A']
        calls == [['a'], ['a']]
        store.inFlightSize() == 0

        where:
        failure << [new IllegalStateException('cache down'), new ValueCache.ValueCachingNotSupported()]
    }

    def "invalidating a key deletes it in the cache and the next call loads it again"() {
        given:
        await(store.resolve(['a', 'b'], immediate))
        calls.clear()

        when:
        invalidate('a')
        def result = await(store.resolve(['a', 'b'], immediate))

        then:
        cache.deletes == ['a']
        result == [a: 'A', b: 'B']
        calls == [['a']]
    }

    def "invalidating every key clears the cache"() {
        given:
        await(store.resolve(['a', 'b'], immediate))

        when:
        store.invalidateAll()

        then:
        cache.clears.get() == 1
        cache.values.isEmpty()
    }

    def "a key that is invalidated while its load is in progress is not stored, and the waiting calls still get the value"() {
        given:
        def release = new CompletableFuture<Map<String, String>>()
        def owner = store.resolve(['a'], { release })
        def joiner = store.resolve(['a'], { throw new AssertionError('a joiner never loads') })

        when:
        invalidate('a')
        release.complete([a: 'old'])

        then:
        await(owner) == [a: 'old']
        await(joiner) == [a: 'old']
        cache.sets.isEmpty()
        cache.values.isEmpty()
        store.inFlightSize() == 0
        await(store.resolve(['a'], immediate)) == [a: 'A']
    }

    def "invalidating every key while a load is in progress stores nothing of that load"() {
        given:
        def release = new CompletableFuture<Map<String, String>>()
        def owner = store.resolve(['a', 'b'], { release })

        when:
        store.invalidateAll()
        release.complete([a: 'old', b: 'old'])

        then:
        await(owner) == [a: 'old', b: 'old']
        cache.sets.isEmpty()
        cache.clears.get() == 1
        store.inFlightSize() == 0
    }

    def "invalidating a key while its value is on its way to the cache deletes it again when the store lands, and waits for that"() {
        given: 'the loaded value is in flight to a cache that lands it only when the gate opens'
        cache.setGate = new CompletableFuture<Void>()
        await(store.resolve(['a'], immediate))
        def pool = Executors.newSingleThreadExecutor()

        when:
        def invalidation = CompletableFuture.runAsync({ invalidate('a') }, pool)
        Thread.sleep(200)

        then: 'the delete ran, and the invalidation still waits for the store that it overtook'
        cache.deletes == ['a']
        !invalidation.isDone()

        when:
        cache.setGate.complete(null)
        invalidation.get(10, TimeUnit.SECONDS)

        then: 'the store landed after the delete, so the key was deleted again and nothing stale is left'
        cache.deletes == ['a', 'a']
        cache.values.isEmpty()
        store.inFlightSize() == 0

        cleanup:
        pool.shutdownNow()
    }

    def "invalidating every key while a value is on its way to the cache leaves no stale key"() {
        given:
        cache.setGate = new CompletableFuture<Void>()
        await(store.resolve(['a', 'b'], immediate))
        def pool = Executors.newSingleThreadExecutor()

        when:
        def invalidation = CompletableFuture.runAsync({ store.invalidateAll() }, pool)
        Thread.sleep(200)

        then:
        cache.clears.get() == 1
        !invalidation.isDone()

        when:
        cache.setGate.complete(null)
        invalidation.get(10, TimeUnit.SECONDS)

        then:
        cache.deletes.sort() == ['a', 'b']
        cache.values.isEmpty()

        cleanup:
        pool.shutdownNow()
    }

    def "an invalidation waits for the delete of the cache"() {
        given:
        cache.deleteGate = new CompletableFuture<Void>()
        def pool = Executors.newSingleThreadExecutor()

        when:
        def invalidation = CompletableFuture.runAsync({ invalidate('a') }, pool)
        Thread.sleep(200)

        then:
        !invalidation.isDone()

        when:
        cache.deleteGate.complete(null)
        invalidation.get(10, TimeUnit.SECONDS)

        then:
        invalidation.isDone()

        cleanup:
        pool.shutdownNow()
    }

    def "a cache that fails to delete or clear fails the invalidation, after every key was tried"() {
        given:
        cache.deleteFailure = new IllegalStateException('cache down')

        when:
        invalidate('a', 'b')

        then:
        def e = thrown(IllegalStateException)
        e.message.contains("'names'")
        e.message.contains('cache down')
        e.cause.message == 'cache down'
        cache.deletes.sort() == ['a', 'b']

        when:
        store.invalidateAll()

        then:
        thrown(IllegalStateException)
        cache.clears.get() == 1
    }

    def "a cache whose delete throws fails the invalidation instead of escaping unwrapped"() {
        given:
        def throwing = Mock(ValueCache)
        throwing.delete(_) >> { throw new ValueCache.ValueCachingNotSupported() }
        def local = new ValueCacheSharedLoaderStore<String, String>('names', throwing, [])

        when:
        local.invalidateKeys(['a'] as Set, { it })

        then:
        thrown(IllegalStateException)
    }

    def "a listener that throws never fails a load"() {
        given:
        def faulty = new GraphQLSharedLoaderListener() {
            @Override
            void lookup(String loader, int hits, int coalesced, int misses) {
                throw new IllegalStateException('listener')
            }
        }
        def local = new ValueCacheSharedLoaderStore<String, String>('names', cache, [faulty])

        expect:
        await(local.resolve(['a'], immediate)) == [a: 'A']
    }

    def "concurrent loads and invalidations from several threads neither deadlock nor lose an answer, and nothing stays in flight"() {
        given:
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
                        invalidate(key)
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

        then:
        failures.isEmpty()
        after == [k0: 'fresh']
        store.inFlightSize() == 0

        cleanup:
        pool.shutdownNow()
    }
}
