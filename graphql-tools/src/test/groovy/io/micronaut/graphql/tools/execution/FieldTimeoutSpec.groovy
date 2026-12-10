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
package io.micronaut.graphql.tools.execution

import graphql.ExecutionResult
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.internal.execution.timeout.TimeoutScheduler
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import spock.util.concurrent.PollingConditions

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The per-field timeouts: {@code execution.field-timeout} and {@code execution.field-timeouts}. */
class FieldTimeoutSpec extends AbstractSpec {

    static final String SPEC_NAME = 'FieldTimeoutSpec'
    static final String DEFAULT = 'micronaut.graphql.tools.execution.field-timeout'
    static final String ENTRIES = 'micronaut.graphql.tools.execution.field-timeouts'

    static final AtomicInteger TIMERS = new AtomicInteger()
    static final AtomicInteger CHILD_CALLS = new AtomicInteger()
    static final AtomicInteger WRITES = new AtomicInteger()
    static volatile CompletableFuture<Object> LATE = new CompletableFuture<>()

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  hello: String
  sibling: String
  slow: String
  slowNonNull: String!
  delayed: String
  timely: String
  ready: String
  late: Late
  node: Node
}

type Mutation {
  slowMutation: String
  writeLater: String
}

type Subscription {
  ticks: String
}

type Late {
  child: String
}

type Node {
  name: String
  stuck: String!
}
"""

    void setup() {
        TIMERS.set(0)
        CHILD_CALLS.set(0)
        WRITES.set(0)
        LATE = new CompletableFuture<>()
    }

    private ExecutionResult run(String query) {
        getGraphQLBean().executeAsync(graphql.ExecutionInput.newExecutionInput(query).build()).get(3, TimeUnit.SECONDS)
    }

    void "a slow nullable field is null with one FIELD_TIMEOUT error at its path, and its siblings are returned"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(ENTRIES + '[Query.slow]'): '200ms'])

        when:
        def result = run('{ slow sibling }')

        then:
        result.data == [slow: null, sibling: 'sibling']
        result.errors.size() == 1
        result.errors[0].path == ['slow']
        result.errors[0].extensions.code == 'FIELD_TIMEOUT'
        result.errors[0].message.contains('Query.slow')
    }

    void "a late result of a timed-out field is dropped: its children never resolve"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(ENTRIES + '[Query.late]'): '200ms'])

        when:
        def result = run('{ late { child } sibling }')
        LATE.complete(new Late())
        Thread.sleep(300)

        then:
        result.data == [late: null, sibling: 'sibling']
        result.errors*.extensions.code == ['FIELD_TIMEOUT']
        CHILD_CALLS.get() == 0
    }

    void "a non-null field that times out sends its null to the nearest nullable parent"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(ENTRIES + '[Node.stuck]'): '200ms'])

        when:
        def result = run('{ node { name stuck } sibling }')

        then:
        result.data == [node: null, sibling: 'sibling']
        result.errors.size() == 1
        result.errors[0].path == ['node', 'stuck']
        result.errors[0].extensions.code == 'FIELD_TIMEOUT'
    }

    void "a non-null root field that times out makes data null"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(ENTRIES + '[Query.slowNonNull]'): '200ms'])

        when:
        def result = run('{ slowNonNull sibling }')

        then:
        result.data == null
        result.errors*.extensions.code == ['FIELD_TIMEOUT']
    }

    void "the default covers every field that waits, mutation root fields included"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(DEFAULT): '200ms'])

        when:
        def query = run('{ slow sibling }')
        def mutation = run('mutation { slowMutation }')

        then:
        query.data == [slow: null, sibling: 'sibling']
        query.errors*.extensions.code == ['FIELD_TIMEOUT']
        mutation.data == [slowMutation: null]
        mutation.errors*.extensions.code == ['FIELD_TIMEOUT']
    }

    void "an entry of a field wins over the default, shorter"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(DEFAULT): '5s', (ENTRIES + '[Query.slow]'): '200ms'])

        when:
        long start = System.nanoTime()
        def result = run('{ slow }')
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)

        then:
        result.errors*.extensions.code == ['FIELD_TIMEOUT']
        millis < 2500
    }

    void "an entry of a field wins over the default, longer: a result slower than the default is returned"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(DEFAULT): '50ms', (ENTRIES + '[Query.delayed]'): '10s'])

        when:
        def result = run('{ delayed }')

        then: 'delayed completes after 400ms, so only the entry (10s) lets it through'
        result.errors.isEmpty()
        result.data == [delayed: 'late but in time']
    }

    void "a field that is not listed has no timeout when only entries are set"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(ENTRIES + '[Query.slow]'): '5s'])

        when:
        def result = run('{ delayed }')

        then:
        result.errors.isEmpty()
        result.data == [delayed: 'late but in time']
        TIMERS.get() == 0
    }

    void "no timer is created when no key is set, nor for a result that is already complete or a plain value"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        def result = run('{ hello ready timely delayed }')

        then:
        result.errors.isEmpty()
        TIMERS.get() == 0

        when:
        TIMERS.set(0)
        applicationContext.close()
        startContext(SCHEMA, SPEC_NAME, [(DEFAULT): '5s'])
        def configured = run('{ hello ready node { name } }')

        then:
        configured.errors.isEmpty()
        TIMERS.get() == 0
    }

    void "a timer that finishes in time is cancelled and leaves nothing in the queue"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(DEFAULT): '1h'])
        def scheduler = applicationContext.getBean(TimeoutScheduler)

        when:
        def result = run('{ timely delayed }')

        then:
        result.data == [timely: 'on time', delayed: 'late but in time']
        TIMERS.get() == 2
        new PollingConditions(timeout: 10).eventually { assert scheduler.queue.size() == 0 }
    }

    void "a subscription field is not covered by the default, even when its stream is established after the default"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(DEFAULT): '100ms'])

        when: 'the root field returns its publisher after 1s, ten times the default'
        def result = run('subscription { ticks }')

        then:
        result.errors.isEmpty()
        TIMERS.get() == 0
    }

    void "a mutation that times out is not cancelled: its write can still commit after the response"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(ENTRIES + '[Mutation.writeLater]'): '100ms'])

        when:
        def result = run('mutation { writeLater }')

        then:
        result.data == [writeLater: null]
        result.errors*.extensions.code == ['FIELD_TIMEOUT']

        and: 'the resolver keeps running after the response and commits its write'
        new PollingConditions(timeout: 5).eventually { assert WRITES.get() == 1 }
    }

    void "an invalid configuration fails the startup: #name"() {
        when:
        startContext(SCHEMA, SPEC_NAME, config)
        getGraphQLBean()

        then:
        def e = thrown(Exception)
        text(e).toLowerCase().contains(expected.toLowerCase())

        where:
        name                         | config                                           | expected
        'a default of zero'          | [(DEFAULT): '0s']                                | 'field-timeout'
        'a negative default'         | [(DEFAULT): '-1s']                               | 'field-timeout'
        'an entry of zero'           | [(ENTRIES + '[Query.slow]'): '0s']               | 'Query.slow'
        'an unknown type'            | [(ENTRIES + '[Nothing.slow]'): '1s']             | 'Nothing.slow'
        'an unknown field'           | [(ENTRIES + '[Query.nothing]'): '1s']            | 'Query.nothing'
        'a name that is no coordinate' | [(ENTRIES + '[slow]'): '1s']                   | 'slow'
        'a subscription root field'  | [(ENTRIES + '[Subscription.ticks]'): '1s']       | 'Subscription.ticks'
    }

    private static String text(Throwable e) {
        StringBuilder text = new StringBuilder()
        for (Throwable t = e; t != null; t = t.cause) {
            text.append(t.message).append(' ')
        }
        text.toString()
    }

    @GraphQLType
    static class Late {
    }

    @GraphQLType
    static class Node {
        String name
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Replaces(TimeoutScheduler)
    static class CountingScheduler extends TimeoutScheduler {
        @Override
        ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
            TIMERS.incrementAndGet()
            super.schedule(command, delay, unit)
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        String hello() { 'world' }

        String sibling() { 'sibling' }

        CompletionStage<String> slow() { new CompletableFuture<String>() }

        CompletionStage<String> slowNonNull() { new CompletableFuture<String>() }

        CompletionStage<String> delayed() {
            CompletableFuture.supplyAsync({ Thread.sleep(400); 'late but in time' })
        }

        CompletionStage<String> timely() {
            CompletableFuture.supplyAsync({ Thread.sleep(50); 'on time' })
        }

        CompletionStage<String> ready() { CompletableFuture.completedFuture('ready') }

        CompletionStage<Late> late() { LATE as CompletionStage<Late> }

        Node node() { new Node(name: 'n') }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Mutation {
        CompletionStage<String> slowMutation() { new CompletableFuture<String>() }

        CompletionStage<String> writeLater() {
            CompletableFuture.supplyAsync({ Thread.sleep(400); WRITES.incrementAndGet(); 'written' })
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Subscription {
        CompletionStage<Publisher<String>> ticks() {
            CompletableFuture.supplyAsync({ Thread.sleep(1000); Flux.just('tick') as Publisher<String> })
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLTypeResolver(Late)
    static class LateFields {
        String child(Late late) {
            CHILD_CALLS.incrementAndGet()
            'child'
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLTypeResolver(Node)
    static class NodeFields {
        CompletionStage<String> stuck(Node node) { new CompletableFuture<String>() }
    }
}
