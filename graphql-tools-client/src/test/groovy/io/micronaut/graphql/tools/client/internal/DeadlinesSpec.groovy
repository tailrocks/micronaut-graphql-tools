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
package io.micronaut.graphql.tools.client.internal

import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import org.reactivestreams.Subscription
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The timer of a deadline: it fails the call and cancels its exchange when the deadline passes, and it leaves nothing behind when the
 * call ends first, however the call ends.
 */
class DeadlinesSpec extends Specification {

    private static Call<Object> call(AtomicInteger cancelled) {
        def call = new Call<Object>(null, Argument.OBJECT_ARGUMENT, false, false, Outcome.RESPONSE, null)
        call.onSubscribe([request: { long n -> }, cancel: { cancelled.incrementAndGet() }] as Subscription)
        call
    }

    void "a deadline that passes fails the call as a timeout and cancels the exchange"() {
        given:
        def cancelled = new AtomicInteger()
        def call = call(cancelled)

        when:
        Deadlines.arm(call, call.resultFuture(), TimeUnit.MILLISECONDS.toNanos(50))
        call.get(10, TimeUnit.SECONDS)

        then:
        def e = thrown(ExecutionException)
        e.cause instanceof GraphQLTransportException
        e.cause.timeout
        e.cause.code == 'transport-timeout'
        cancelled.get() == 1
    }

    void "a call that ends first completes the token of its deadline, which the JDK takes out of its timer queue"() {
        given:
        def call = call(new AtomicInteger())

        when:
        def token = Deadlines.arm(call, call.resultFuture(), TimeUnit.MINUTES.toNanos(5))

        then:
        !token.done

        when:
        action.call(call)

        then:
        token.done
        !token.completedExceptionally

        where:
        action << [{ c -> c.complete('done') }, { c -> c.completeExceptionally(new IllegalStateException()) }, { c -> c.cancel(true) }]
    }

    void "a call that completed before its deadline is not cancelled by it"() {
        given:
        def cancelled = new AtomicInteger()
        def call = call(cancelled)

        when:
        def token = Deadlines.arm(call, call.resultFuture(), TimeUnit.MILLISECONDS.toNanos(100))
        call.complete('done')
        Thread.sleep(300)

        then:
        token.done
        cancelled.get() == 0
        call.get() == 'done'
    }

    void "the call is failed on a thread of its own, after the exchange was cancelled"() {
        given:
        def cancelled = new AtomicInteger()
        def call = call(cancelled)
        def thread = new CompletableFuture<String>()
        def cancelledAtCompletion = new CompletableFuture<Integer>()
        call.resultFuture().whenComplete { value, failure ->
            thread.complete(Thread.currentThread().name)
            cancelledAtCompletion.complete(cancelled.get())
        }

        when:
        Deadlines.arm(call, call.resultFuture(), TimeUnit.MILLISECONDS.toNanos(50))

        then:
        thread.get(10, TimeUnit.SECONDS).startsWith(Deadlines.THREAD_PREFIX)
        cancelledAtCompletion.get() == 1
    }

    void "a deadline that fires after the call completed changes nothing"() {
        given:
        def cancelled = new AtomicInteger()
        def call = call(cancelled)
        call.complete('done')

        when:
        call.expire(new IllegalStateException('late'), { it.run() } as Executor)

        then:
        call.get() == 'done'
        cancelled.get() == 0
    }

    void "a call whose executor refuses the completion is still failed, with the refusal suppressed"() {
        given:
        def cancelled = new AtomicInteger()
        def call = call(cancelled)
        def failure = new IllegalStateException('timed out')
        def refusal = new RejectedExecutionException('no thread')

        when:
        call.expire(failure, { throw refusal } as Executor)
        call.get(1, TimeUnit.SECONDS)

        then:
        def e = thrown(ExecutionException)
        e.cause.is(failure)
        failure.suppressed.toList() == [refusal]
        cancelled.get() == 1
    }

    void "a call whose executor cannot start a thread is still failed"() {
        given:
        def call = call(new AtomicInteger())
        def failure = new IllegalStateException('timed out')

        when:
        call.expire(failure, { throw new OutOfMemoryError('unable to create native thread') } as Executor)
        call.get(1, TimeUnit.SECONDS)

        then:
        thrown(ExecutionException)
        failure.suppressed*.class == [OutOfMemoryError]
    }

    void "a transport that blocks on cancel delays no other deadline"() {
        given: 'a call whose exchange blocks when it is cancelled'
        def entered = new CountDownLatch(1)
        def release = new CountDownLatch(1)
        def blocking = new Call<Object>(null, Argument.OBJECT_ARGUMENT, false, false, Outcome.RESPONSE, null)
        blocking.onSubscribe([request: { long n -> }, cancel: { entered.countDown(); release.await(30, TimeUnit.SECONDS) }] as Subscription)
        def other = call(new AtomicInteger())

        when:
        Deadlines.arm(blocking, blocking.resultFuture(), TimeUnit.MILLISECONDS.toNanos(50))
        assert entered.await(10, TimeUnit.SECONDS)
        Deadlines.arm(other, other.resultFuture(), TimeUnit.MILLISECONDS.toNanos(50))
        other.get(10, TimeUnit.SECONDS)

        then:
        thrown(ExecutionException)
        !blocking.done

        cleanup:
        release.countDown()
    }

    void "a duration is converted to nanoseconds, and an enormous one saturates"() {
        expect:
        Deadlines.nanos(Duration.ofMillis(5)) == 5_000_000L
        Deadlines.nanos(Duration.ofSeconds(Long.MAX_VALUE)) == Long.MAX_VALUE
    }

    void "a duration that is not positive is refused"() {
        when:
        Deadlines.nanos(duration)

        then:
        thrown(IllegalArgumentException)

        where:
        duration << [Duration.ZERO, Duration.ofMillis(-1)]
    }
}
