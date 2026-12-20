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

import org.dataloader.DataLoader
import org.dataloader.DataLoaderFactory
import org.dataloader.MappedBatchLoader
import spock.lang.Specification

import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.function.LongSupplier

/**
 * Executions that each have a {@code DataLoader} of their own for one shared store: a load that one execution has dispatched is
 * joined by the others, and no way an execution ends (a failure, a cancel, a timeout, a dispatch that never comes) changes what
 * the others get. A load that is only queued is never shared, because it completes only when its own execution dispatches.
 */
class SharedLoaderSingleFlightSpec extends Specification {

    List<List<String>> calls = Collections.synchronizedList([])
    List<CompletableFuture<Map<String, String>>> gates = Collections.synchronizedList([])

    /** a batch function that records the call and answers when the test completes the gate of the call */
    def gated = { List<String> keys ->
        calls.add(new ArrayList<>(keys))
        def gate = new CompletableFuture<Map<String, String>>()
        gates.add(gate)
        gate
    }

    static SharedLoaderStore<String, String> newStore(String kind) {
        kind == 'lru'
                ? new LruSharedLoaderStore<String, String>('names', 10, null, { System.nanoTime() } as LongSupplier, [])
                : new ValueCacheSharedLoaderStore<String, String>('names', new ValueCacheSharedLoaderStoreSpec.FakeCache(), [])
    }

    /** the {@code DataLoader} that one execution has for the store */
    static DataLoader<String, String> operation(SharedLoaderStore<String, String> store, Closure batch) {
        DataLoaderFactory.newMappedDataLoader({ Set<String> keys ->
            store.resolve(new ArrayList<>(keys), { List<String> owned -> batch.call(owned) })
        } as MappedBatchLoader<String, String>)
    }

    static String value(CompletableFuture<String> future) {
        future.get(10, TimeUnit.SECONDS)
    }

    /** whether a future ended with a cancellation, itself or as a cause; a wait that times out fails the test */
    static boolean cancelled(CompletableFuture<?> future) {
        Throwable failure = future.handle { value, error -> error }.get(10, TimeUnit.SECONDS)
        while (failure != null && !(failure instanceof CancellationException)) {
            failure = failure.cause
        }
        failure instanceof CancellationException
    }

    /** the failure of a future, which must fail: a wait that times out is an error of the test, not a failure */
    static Throwable failureOf(CompletableFuture<?> future) {
        try {
            future.get(10, TimeUnit.SECONDS)
        } catch (ExecutionException e) {
            return e.cause
        }
        throw new AssertionError('the future completed with a value')
    }

    def "executions that overlap on one cold key make one batch call"() {
        given:
        def store = newStore(kind)
        def first = operation(store, gated)
        def second = operation(store, gated)
        def third = operation(store, gated)

        when:
        def a = first.load('k')
        first.dispatch()
        def b = second.load('k')
        second.dispatch()
        def c = third.load('k')
        third.dispatch()
        gates[0].complete([k: 'K'])

        then:
        value(a) == 'K'
        value(b) == 'K'
        value(c) == 'K'
        calls == [['k']]
        store.inFlightSize() == 0

        where:
        kind << ['lru', 'valueCache']
    }

    def "a load that was never dispatched does not block another execution"() {
        given:
        def store = newStore(kind)
        def abandoned = operation(store, gated)
        def other = operation(store, gated)

        when:
        def queued = abandoned.load('k')
        def answered = other.load('k')
        other.dispatch()
        gates[0].complete([k: 'K'])

        then:
        value(answered) == 'K'
        calls == [['k']]
        !queued.isDone()

        where:
        kind << ['lru', 'valueCache']
    }

    def "a load that fails fails each joined execution once and is not kept"() {
        given:
        def store = newStore(kind)
        def leader = operation(store, gated)
        def a = leader.load('k')
        leader.dispatch()
        def second = operation(store, gated)
        def b = second.load('k')
        second.dispatch()
        def boom = new IllegalStateException('boom')

        when:
        gates[0].completeExceptionally(boom)
        def first = failureOf(a)
        def joined = failureOf(b)

        then:
        first instanceof IllegalStateException
        first.message == 'boom'
        joined instanceof IllegalStateException
        joined.message == 'boom'
        calls == [['k']]
        store.inFlightSize() == 0

        when: 'the next execution loads again'
        def next = operation(store, gated)
        def c = next.load('k')
        next.dispatch()
        gates[1].complete([k: 'K'])

        then:
        value(c) == 'K'
        calls == [['k'], ['k']]

        where:
        kind << ['lru', 'valueCache']
    }

    def "a batch stage that is cancelled fails each joined execution once and is not kept"() {
        given:
        def store = newStore(kind)
        def leader = operation(store, gated)
        def a = leader.load('k')
        leader.dispatch()
        def second = operation(store, gated)
        def b = second.load('k')
        second.dispatch()

        when:
        gates[0].cancel(true)

        then:
        cancelled(a)
        cancelled(b)
        calls == [['k']]
        store.inFlightSize() == 0

        when: 'the next execution loads again'
        def next = operation(store, gated)
        def c = next.load('k')
        next.dispatch()
        gates[1].complete([k: 'K'])

        then:
        value(c) == 'K'
        calls == [['k'], ['k']]

        where:
        kind << ['lru', 'valueCache']
    }

    def "cancelling the future of the execution that loads does not fail the executions that joined"() {
        given:
        def store = newStore(kind)
        def leader = operation(store, gated)
        def follower = operation(store, gated)
        def a = leader.load('k')
        leader.dispatch()
        def b = follower.load('k')
        follower.dispatch()

        when:
        a.cancel(true)
        gates[0].complete([k: 'K'])

        then:
        a.isCancelled()
        value(b) == 'K'
        calls == [['k']]
        store.inFlightSize() == 0

        where:
        kind << ['lru', 'valueCache']
    }

    def "a timeout of the future of the execution that loads does not fail the executions that joined"() {
        given:
        def store = newStore(kind)
        def leader = operation(store, gated)
        def follower = operation(store, gated)
        def a = leader.load('k')
        leader.dispatch()
        def b = follower.load('k')
        follower.dispatch()

        when:
        a.orTimeout(50, TimeUnit.MILLISECONDS)

        then: 'the leader gets its own timeout'
        failureOf(a) instanceof java.util.concurrent.TimeoutException
        !b.isDone()

        when:
        gates[0].complete([k: 'K'])

        then:
        value(b) == 'K'
        calls == [['k']]

        where:
        kind << ['lru', 'valueCache']
    }

    def "cancelling or timing out a joined execution affects only that execution"() {
        given:
        def store = newStore(kind)
        def leader = operation(store, gated)
        def a = leader.load('k')
        leader.dispatch()
        def cancelledOperation = operation(store, gated)
        def cancelled = cancelledOperation.load('k')
        cancelledOperation.dispatch()
        def timedOutOperation = operation(store, gated)
        def timedOut = timedOutOperation.load('k')
        timedOutOperation.dispatch()
        def lastOperation = operation(store, gated)
        def last = lastOperation.load('k')
        lastOperation.dispatch()

        when:
        cancelled.cancel(true)
        timedOut.orTimeout(50, TimeUnit.MILLISECONDS)

        then:
        failureOf(timedOut) instanceof java.util.concurrent.TimeoutException
        !a.isDone()
        !last.isDone()

        when:
        gates[0].complete([k: 'K'])

        then:
        value(a) == 'K'
        value(last) == 'K'
        cancelled.isCancelled()
        calls == [['k']]
        store.inFlightSize() == 0

        where:
        kind << ['lru', 'valueCache']
    }

    def "an execution that waits for another key is not joined to the load of this one"() {
        given:
        def store = newStore(kind)
        def first = operation(store, gated)
        def second = operation(store, gated)

        when:
        def a = first.load('a')
        first.dispatch()
        def b = second.load('b')
        second.dispatch()
        gates[1].complete([b: 'B'])

        then:
        value(b) == 'B'
        !a.isDone()
        calls == [['a'], ['b']]

        when:
        gates[0].complete([a: 'A'])

        then:
        value(a) == 'A'

        where:
        kind << ['lru', 'valueCache']
    }

    def "an invalidation during a load ends the flight for the executions that come after it"() {
        given:
        def store = newStore(kind)
        def first = operation(store, gated)
        def second = operation(store, gated)
        def a = first.load('k')
        first.dispatch()

        when:
        store.invalidateAll()
        def b = second.load('k')
        second.dispatch()
        gates[1].complete([k: 'new'])
        gates[0].complete([k: 'old'])

        then:
        value(b) == 'new'
        value(a) == 'old'
        calls == [['k'], ['k']]
        store.inFlightSize() == 0

        where:
        kind << ['lru', 'valueCache']
    }

}
