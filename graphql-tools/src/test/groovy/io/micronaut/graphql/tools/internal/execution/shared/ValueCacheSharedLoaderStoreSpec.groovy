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
import spock.util.concurrent.PollingConditions
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.slf4j.LoggerFactory

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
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
        /** when set, every delete after this many fails */
        volatile Integer failDeletesAfter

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
            if (setGate != null) {
                // the values land (or the store fails) only when the gate opens, as a slow remote cache would answer
                return setGate.thenApply {
                    if (setFailure != null) {
                        throw new CompletionException(setFailure)
                    }
                    values.putAll(batch)
                    newValues
                }
            }
            if (setFailure != null) {
                return CompletableFuture.<List<String>> failedFuture(setFailure)
            }
            values.putAll(batch)
            CompletableFuture.completedFuture(newValues)
        }

        @Override
        CompletableFuture<Void> delete(String key) {
            deletes << key
            if (deleteFailure != null || (failDeletesAfter != null && deletes.size() > failDeletesAfter)) {
                return CompletableFuture.<Void> failedFuture(deleteFailure ?: new IllegalStateException('cache down'))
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

    /** Runs the work on the pool, and returns once the work has started, so that "not done yet" says that it waits and not that it never ran. */
    private static CompletableFuture<Void> background(ExecutorService pool, Closure work) {
        def started = new CountDownLatch(1)
        def future = CompletableFuture.runAsync({ started.countDown(); work.call() }, pool)
        assert started.await(10, TimeUnit.SECONDS)
        future
    }

    private static void eventually(Closure conditions) {
        new PollingConditions(timeout: 10).eventually(conditions)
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
        def invalidation = background(pool) { invalidate('a') }
        eventually { assert cache.deletes == ['a'] }

        then: 'the delete ran, and the invalidation still waits for the store that it overtook'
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
        def invalidation = background(pool) { store.invalidateAll() }
        eventually { assert cache.clears.get() == 1 }

        then:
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
        def invalidation = background(pool) { invalidate('a') }
        eventually { assert cache.deletes == ['a'] }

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

    def "two overlapping invalidations both wait for the value that is still on its way, and neither returns while it can land"() {
        given: 'a value whose store is slow, and a delete that is slow once the store has landed'
        cache.setGate = new CompletableFuture<Void>()
        await(store.resolve(['a'], immediate))
        def pool = Executors.newFixedThreadPool(2)

        when: 'two invalidations of the key run while the store is pending'
        def first = background(pool) { invalidate('a') }
        eventually { assert cache.deletes == ['a'] }
        def second = background(pool) { invalidate('a') }
        eventually { assert cache.deletes == ['a', 'a'] }

        then: 'the second one does not return on the strength of its own delete'
        !first.isDone()
        !second.isDone()

        when: 'the store lands while the delete that repairs it is held'
        cache.deleteGate = new CompletableFuture<Void>()
        cache.setGate.complete(null)
        eventually { assert cache.values == [a: 'A'] && cache.deletes.size() == 3 }

        then: 'the stale value is in the cache and neither call has returned'
        !first.isDone()
        !second.isDone()

        when:
        cache.deleteGate.complete(null)
        first.get(10, TimeUnit.SECONDS)
        second.get(10, TimeUnit.SECONDS)

        then: 'when the second call returned, the cache was empty'
        cache.values.isEmpty()
        store.inFlightSize() == 0

        cleanup:
        pool.shutdownNow()
    }

    def "an invalidation from a continuation of a load result returns: the store is issued before the callers complete"() {
        given:
        cache.setGate = new CompletableFuture<Void>()
        def batch = new CompletableFuture<Map<String, String>>()
        def invalidated = new CompletableFuture<Void>()
        def pool = Executors.newSingleThreadExecutor()
        store.resolve(['a'], { batch }).thenAccept {
            invalidate('a')
            invalidated.complete(null)
        }

        when: 'the batch function completes on another thread, so the continuation runs there'
        pool.submit { batch.complete([a: 'A']) }

        then: 'the set was issued although the continuation is already waiting for it'
        eventually { assert cache.sets == [[a: 'A']] && cache.deletes == ['a'] }
        !invalidated.isDone()

        when:
        cache.setGate.complete(null)
        invalidated.get(10, TimeUnit.SECONDS)

        then:
        cache.values.isEmpty()
        cache.deletes == ['a', 'a']

        cleanup:
        pool.shutdownNow()
    }

    def "an invalidation while the lookup of the cache is pending stores nothing of that load"() {
        given:
        def lookup = new CompletableFuture<List<Try<String>>>()
        cache.lookup = { keys -> lookup }
        def owner = store.resolve(['a'], immediate)

        when:
        invalidate('a')
        lookup.complete([Try.<String> failed(new NoSuchElementException('a'))])

        then:
        await(owner) == [a: 'A']
        cache.deletes == ['a']
        cache.sets.isEmpty()
        cache.values.isEmpty()
        store.inFlightSize() == 0
    }

    def "the key is deleted again when the store that was overtaken failed"() {
        given:
        cache.setGate = new CompletableFuture<Void>()
        cache.setFailure = new IllegalStateException('cache down')
        await(store.resolve(['a'], immediate))
        def pool = Executors.newSingleThreadExecutor()

        when:
        def invalidation = background(pool) { invalidate('a') }
        eventually { assert cache.deletes == ['a'] }
        cache.setGate.complete(null)
        invalidation.get(10, TimeUnit.SECONDS)

        then: 'a failed store is no failed invalidation, and the key was deleted again anyway'
        cache.deletes == ['a', 'a']
        cache.values.isEmpty()
        store.inFlightSize() == 0

        cleanup:
        pool.shutdownNow()
    }

    def "an invalidation fails when the delete that repairs an overtaken store fails"() {
        given:
        cache.setGate = new CompletableFuture<Void>()
        cache.failDeletesAfter = 1
        await(store.resolve(['a'], immediate))
        def pool = Executors.newSingleThreadExecutor()

        when:
        def invalidation = background(pool) { invalidate('a') }
        eventually { assert cache.deletes == ['a'] }
        cache.setGate.complete(null)
        invalidation.get(10, TimeUnit.SECONDS)

        then:
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause instanceof IllegalStateException
        e.cause.message.contains("'names'")
        cache.deletes == ['a', 'a']

        cleanup:
        pool.shutdownNow()
    }

    def "a key of another type than the cache's is skipped by an invalidation"() {
        given:
        def typed = Mock(ValueCache)
        typed.delete(_) >> { throw new ClassCastException('not a String') }
        def local = new ValueCacheSharedLoaderStore<String, String>('names', typed, [])

        when:
        local.invalidateKeys([42] as Set, { it })

        then:
        noExceptionThrown()
    }

    def "a cache that cannot delete or clear fails the invalidation"() {
        given:
        def unsupported = Mock(ValueCache)
        unsupported.delete(_) >> { throw new ValueCache.ValueCachingNotSupported() }
        unsupported.clear() >> { throw new ValueCache.ValueCachingNotSupported() }
        def local = new ValueCacheSharedLoaderStore<String, String>('names', unsupported, [])

        when:
        local.invalidateKeys(['a'] as Set, { it })

        then:
        thrown(IllegalStateException)

        when:
        local.invalidateAll()

        then:
        thrown(IllegalStateException)
    }

    def "the lists that the store hands to the cache cannot be changed by the cache"() {
        given:
        def seen = []
        def spying = Mock(ValueCache)
        spying.getValues(_) >> { List keys -> seen << keys; CompletableFuture.completedFuture([Try.failed(new NoSuchElementException())]) }
        spying.setValues(_, _) >> { List keys, List values -> seen << keys << values; CompletableFuture.completedFuture(values) }
        def local = new ValueCacheSharedLoaderStore<String, String>('names', spying, [])

        when:
        await(local.resolve(['a'], immediate))
        seen.each { it.add('x') }

        then:
        thrown(UnsupportedOperationException)
    }

    def "the first failure of a lookup and the first failure of a store are logged at WARN, and later ones are not"() {
        given:
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        def logger = (Logger) LoggerFactory.getLogger(ValueCacheSharedLoaderStore)
        logger.addAppender(appender)
        cache.lookup = { keys -> CompletableFuture.failedFuture(new IllegalStateException('cache down')) }
        cache.setFailure = new IllegalStateException('cache down')

        when:
        3.times { await(store.resolve(['a'], immediate)) }

        then:
        appender.list.findAll { it.level == Level.WARN && it.formattedMessage.contains('lookup') }.size() == 1
        appender.list.findAll { it.level == Level.WARN && it.formattedMessage.contains('store loaded values') }.size() == 1

        cleanup:
        logger.detachAppender(appender)
    }

    def "concurrent loads and invalidations over a slow asynchronous cache never leave a value older than the last invalidation"() {
        given: 'a cache whose every call answers after a random delay up to 1.5 ms, three writers over three keys, and readers that keep loads in flight'
        def scheduler = Executors.newScheduledThreadPool(4)
        def delay = { ThreadLocalRandom.current().nextInt(0, 1500) }
        def later = { Closure op ->
            def future = new CompletableFuture()
            scheduler.schedule({
                try {
                    future.complete(op.call())
                } catch (Throwable t) {
                    future.completeExceptionally(t)
                }
            } as Runnable, (long) delay(), TimeUnit.MICROSECONDS)
            future
        }
        def memory = new ConcurrentHashMap<String, Integer>()
        def slow = [
                get       : { String k -> later { memory[k] ?: { throw new NoSuchElementException(k) }() } },
                getValues : { List<String> ks -> later { ks.collect { String k -> memory[k] == null ? Try.failed(new NoSuchElementException(k)) : Try.succeeded(memory[k]) } } },
                set       : { String k, Integer v -> later { memory[k] = v; v } },
                setValues : { List<String> ks, List<Integer> vs -> later { ks.eachWithIndex { String k, int i -> memory[k] = vs[i] }; vs } },
                delete    : { String k -> later { memory.remove(k); null } },
                clear     : { -> later { memory.clear(); null } },
        ] as ValueCache<String, Integer>
        def local = new ValueCacheSharedLoaderStore<String, Integer>('numbers', slow, [])
        def keys = ['k0', 'k1', 'k2']
        def db = keys.collectEntries { [(it): new java.util.concurrent.atomic.AtomicInteger()] }
        def violations = new AtomicLong()
        def verified = new AtomicLong()
        def stop = new AtomicBoolean()
        def pool = Executors.newFixedThreadPool(9)
        def loader = { List<String> ks ->
            later { ks.collectEntries { String k -> [(k): db[k].get()] } }
        }

        when:
        def futures = (0..<3).collect { int writer ->
            pool.submit {
                def random = new Random(writer)
                while (!stop.get()) {
                    String key = keys[random.nextInt(keys.size())]
                    int written = db[key].incrementAndGet()
                    local.invalidateKeys([key] as Set, { it })
                    def cached = memory[key]
                    if (cached != null && cached < written) {
                        violations.incrementAndGet()
                    }
                    def seen = local.resolve([key], loader).toCompletableFuture().get(10, TimeUnit.SECONDS)
                    verified.incrementAndGet()
                    if (seen[key] < written) {
                        violations.incrementAndGet()
                    }
                }
            }
        } + (0..<6).collect { int reader ->
            pool.submit {
                def random = new Random(100 + reader)
                while (!stop.get()) {
                    local.resolve([keys[random.nextInt(keys.size())]], loader).toCompletableFuture().get(10, TimeUnit.SECONDS)
                }
            }
        }
        Thread.sleep(2500)
        stop.set(true)
        futures*.get(30, TimeUnit.SECONDS)
        println "ValueCacheSharedLoaderStore stress: verified=${verified.get()} violations=${violations.get()}"

        then:
        verified.get() > 100
        violations.get() == 0
        eventually { assert local.inFlightSize() == 0 }

        cleanup:
        pool.shutdownNow()
        scheduler.shutdownNow()
    }

    def "a load that began during an invalidation and read the stale value early cannot be joined once the invalidation has returned"() {
        given: 'a cache that holds a stale value, and a delete that is held'
        cache.values['a'] = 'STALE'
        cache.deleteGate = new CompletableFuture<Void>()
        def pool = Executors.newSingleThreadExecutor()
        def invalidation = background(pool) { invalidate('a') }
        eventually { assert cache.deletes == ['a'] }

        and: 'a load that looks the key up now, reads the stale value, and gets its answer late'
        def lookupGate = new CompletableFuture<Void>()
        cache.lookup = { List<String> keys ->
            def read = keys.collect { String key -> Try.succeeded(cache.values[key]) }
            lookupGate.thenApply { read }
        }
        def early = store.resolve(['a'], immediate)

        when: 'the delete finishes and the invalidation returns, while the late lookup is still pending'
        cache.deleteGate.complete(null)
        invalidation.get(10, TimeUnit.SECONDS)

        and: 'a load that starts after the invalidation has returned'
        cache.lookup = null
        def later = store.resolve(['a'], immediate)
        lookupGate.complete(null)

        then: 'it does not join the load that holds the stale value: it gets the value of the loader'
        await(later) == [a: 'A']
        await(early) == [a: 'STALE']

        cleanup:
        pool.shutdownNow()
    }

    def "a batch result whose get throws fails the load, strands no entry, and leaves the invalidations free"() {
        given:
        def broken = new HashMap<String, String>() {
            @Override
            String get(Object key) {
                if (key == 'b') {
                    throw new IllegalStateException('map broke')
                }
                super.get(key)
            }
        }
        broken.putAll([a: 'A', b: 'B'])

        when:
        await(store.resolve(['a', 'b'], { keys -> CompletableFuture.completedFuture(broken) }))

        then:
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause.message == 'map broke'
        cache.sets.isEmpty()
        store.inFlightSize() == 0

        when: 'an invalidation does not wait for a store that was never issued'
        def pool = Executors.newSingleThreadExecutor()
        background(pool) { invalidate('a', 'b'); store.invalidateAll() }.get(10, TimeUnit.SECONDS)

        then:
        noExceptionThrown()

        cleanup:
        pool.shutdownNow()
    }

    def "a batch result whose get throws an Error fails the load too, and strands no entry"() {
        given:
        def broken = new HashMap<String, String>() {
            @Override
            String get(Object key) {
                if (key == 'b') {
                    throw new AssertionError('map broke')
                }
                super.get(key)
            }
        }
        broken.putAll([a: 'A', b: 'B'])
        def future = store.resolve(['a', 'b'], { keys -> CompletableFuture.completedFuture(broken) }).toCompletableFuture()

        when:
        future.get(10, TimeUnit.SECONDS)

        then: 'the callers are not left waiting'
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause instanceof AssertionError
        cache.sets.isEmpty()
        store.inFlightSize() == 0

        when:
        def pool = Executors.newSingleThreadExecutor()
        background(pool) { invalidate('a', 'b'); store.invalidateAll() }.get(10, TimeUnit.SECONDS)

        then:
        noExceptionThrown()

        cleanup:
        pool.shutdownNow()
    }

    def "a ClassCastException of the cache on the delete that repairs an overtaken store is a failed invalidation"() {
        given:
        def throwing = Mock(ValueCache)
        throwing.getValues(_) >> CompletableFuture.completedFuture([Try.failed(new NoSuchElementException())])
        def gate = new CompletableFuture<List>()
        throwing.setValues(_, _) >> gate
        int deletes = 0
        throwing.delete(_) >> { deletes++; if (deletes > 1) { throw new ClassCastException('cache broke') }; CompletableFuture.completedFuture(null) }
        def local = new ValueCacheSharedLoaderStore<String, String>('names', throwing, [])
        await(local.resolve(['a'], immediate))
        def pool = Executors.newSingleThreadExecutor()

        when:
        def invalidation = background(pool) { local.invalidateKeys(['a'] as Set, { it }) }
        eventually { assert deletes == 1 }
        gate.complete(['A'])
        invalidation.get(10, TimeUnit.SECONDS)

        then:
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause instanceof IllegalStateException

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

    def "a value that stands for the failure of its key is handed on and never given to the cache: #failure.class.simpleName"() {
        given:
        def cache = new FakeCache()
        def store = new ValueCacheSharedLoaderStore<String, String>('names', cache, [])
        List<List<String>> calls = []
        def loader = { List<String> keys ->
            calls.add(new ArrayList<>(keys))
            CompletableFuture.completedFuture(keys.collectEntries { [(it): it == 'bad' && calls.size() == 1 ? failure : it.toUpperCase()] })
        }

        when:
        def first = store.resolve(['good', 'bad'], loader).toCompletableFuture().get(10, TimeUnit.SECONDS)
        def second = store.resolve(['good', 'bad'], loader).toCompletableFuture().get(10, TimeUnit.SECONDS)

        then:
        first.bad.is(failure)
        second == [good: 'GOOD', bad: 'BAD']
        calls == [['good', 'bad'], ['bad']]
        cache.sets == [[good: 'GOOD'], [bad: 'BAD']]

        where:
        failure << [new IllegalStateException('down'), Try.failed(new IllegalStateException('down'))]
    }
}
