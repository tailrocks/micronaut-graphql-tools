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

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import graphql.ExecutionResult
import graphql.execution.instrumentation.InstrumentationContext
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters
import graphql.language.Document
import graphql.schema.GraphQLSchema
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.internal.protection.ObserveOnlyLimits
import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language

import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.BlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The protection settings of the library's GraphQL bean: the document cache, the limits, introspection and the timeout. */
class ProtectionSpec extends AbstractSpec {

    static final String SPEC_NAME = 'ProtectionSpec'

    static final AtomicInteger PARSES = new AtomicInteger()
    static final AtomicInteger SECOND_CALLS = new AtomicInteger()
    static volatile CompletableFuture<Object> FIRST = new CompletableFuture<>()
    static final HeldExecutor HELD = new HeldExecutor()

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  hello: String
  node: Node
  first: First
  slowSync: String
  slowAsync: String
  fastHop: String
}

type Node {
  name: String
  child: Node
}

type First {
  second: String
}
"""

    void setup() {
        PARSES.set(0)
        SECOND_CALLS.set(0)
        FIRST = new CompletableFuture<>()
        HELD.tasks.clear()
    }

    void "the same query text is parsed once"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        def results = (1..5).collect { executeQuery('{ hello }') }

        then:
        results.every { it.data == [hello: 'world'] }
        PARSES.get() == 1
    }

    void "a different query text is parsed again, and variables do not change the key"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        executeQuery('{ hello }')
        executeQuery('{ node { name } }')
        executeQuery('{ hello }')

        then:
        PARSES.get() == 2
    }

    void "a query that is invalid stays invalid and is not parsed again"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        def first = executeQuery('{ nothing }')
        def second = executeQuery('{ nothing }')

        then:
        first.errors.size() == 1
        second.errors*.message == first.errors*.message
        PARSES.get() == 1
    }

    void "a cache size of 0 parses every time"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.document-cache-size': 0])

        when:
        3.times { executeQuery('{ hello }') }

        then:
        PARSES.get() == 3
    }

    void "the cache is bounded: the least recently used document goes when it is full"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.document-cache-size': 2])

        when:
        executeQuery('{ hello }')
        executeQuery('{ node { name } }')
        executeQuery('{ hello }')
        executeQuery('{ node { child { name } } }')
        int before = PARSES.get()
        executeQuery('{ hello }')
        int afterRecent = PARSES.get()
        executeQuery('{ node { name } }')

        then:
        before == 3
        afterRecent == 3
        PARSES.get() == 4
    }

    void "a query over the depth limit is rejected with a GraphQL error and a query within it runs"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.max-depth': 3])

        when:
        def within = executeQuery('{ node { child { name } } }')
        def over = executeQuery('{ node { child { child { name } } } }')

        then:
        within.errors.isEmpty()
        within.data.node.child.name == 'leaf'
        over.errors.size() == 1
        over.errors[0].message.toLowerCase().contains('depth')
    }

    void "a query over the complexity limit is rejected with a GraphQL error and a query within it runs"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.max-complexity': 3])

        when:
        def within = executeQuery('{ node { child { name } } }')
        def over = executeQuery('{ node { name child { name } } }')

        then:
        within.errors.isEmpty()
        over.errors.size() == 1
        over.errors[0].message.toLowerCase().contains('complexity')
    }

    void "observe-only depth runs an operation over the limit, and logs its name, the measured depth and the limit without the document"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.max-depth': 3,
                                         'micronaut.graphql.tools.protection.max-depth-observe-only': true])
        def appender = captureObserved()

        when:
        def within = executeQuery('query Within { node { child { name } } }')
        def over = executeQuery('query Deep { node { child { child { name } } } }')
        def messages = appender.list*.formattedMessage

        then:
        within.errors.isEmpty()
        over.errors.isEmpty()
        over.data.node.child.child.name == 'deep'
        messages.size() == 1
        messages[0].contains('Deep')
        messages[0].contains('4')
        messages[0].contains('3')
        messages[0].contains('max-depth')
        !messages[0].contains('child')

        cleanup:
        detachObserved(appender)
    }

    void "observe-only limits cut an operation name of more than 256 characters in their log line"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.max-depth': 3,
                                         'micronaut.graphql.tools.protection.max-depth-observe-only': true])
        def appender = captureObserved()

        when:
        def over = executeQuery("query ${'n' * 300} { node { child { child { name } } } }")
        def messages = appender.list*.formattedMessage

        then:
        over.errors.isEmpty()
        messages.size() == 1
        messages[0].contains('n' * 256 + ' measured')
        !messages[0].contains('n' * 257)

        cleanup:
        detachObserved(appender)
    }

    void "the message of a refused mutation holds at most 256 characters of its name"() {
        when:
        def message = new io.micronaut.graphql.tools.internal.protection.MutationOverGetException('n' * 300).message

        then:
        message.contains("'" + 'n' * 256 + "'")
    }

    void "observe-only complexity runs an operation over the limit, and logs its name, the measured complexity and the limit"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.max-complexity': 3,
                                         'micronaut.graphql.tools.protection.max-complexity-observe-only': true])
        def appender = captureObserved()

        when:
        def over = executeQuery('query Wide { node { name child { name } } }')
        def messages = appender.list*.formattedMessage

        then:
        over.errors.isEmpty()
        over.data.node.name == 'root'
        messages.size() == 1
        messages[0].contains('Wide')
        messages[0].contains('4')
        messages[0].contains('max-complexity')
        !messages[0].contains('name')

        cleanup:
        detachObserved(appender)
    }

    void "observing one limit leaves the other limit enforcing"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.max-depth': 3,
                                         'micronaut.graphql.tools.protection.max-depth-observe-only': true,
                                         'micronaut.graphql.tools.protection.max-complexity': 3])

        when:
        def deepButSmall = executeQuery('{ node { child { child { name } } } }')
        def wide = executeQuery('{ node { name child { name } } }')

        then:
        deepButSmall.errors.size() == 1
        deepButSmall.errors[0].message.toLowerCase().contains('complexity')
        wide.errors.size() == 1
    }

    void "the observer measures exactly what the enforcing limit rejects, on random documents"() {
        given:
        def random = new Random(1114)
        def documents = (1..80).collect { randomDocument(random) }
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.max-depth': 4,
                                         'micronaut.graphql.tools.protection.max-complexity': 6])
        def rejected = documents.findAll { !executeQuery(it).errors.isEmpty() }
        applicationContext.close()
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.max-depth': 4,
                                         'micronaut.graphql.tools.protection.max-depth-observe-only': true,
                                         'micronaut.graphql.tools.protection.max-complexity': 6,
                                         'micronaut.graphql.tools.protection.max-complexity-observe-only': true])
        def appender = captureObserved()

        when:
        def results = documents.collect { document ->
            int before = appender.list.size()
            def result = executeQuery(document)
            [document: document, result: result, observed: appender.list.size() > before]
        }

        then:
        rejected.size() > 5
        rejected.size() < documents.size()
        results.every { it.result.errors.isEmpty() }
        results.findAll { it.observed }*.document == rejected

        cleanup:
        detachObserved(appender)
    }

    private static String randomDocument(Random random) {
        selection(random, 1 + random.nextInt(5))
    }

    private static String selection(Random random, int depth) {
        StringBuilder out = new StringBuilder('{ node ')
        appendNode(out, random, depth)
        out.append(' }').toString()
    }

    private static void appendNode(StringBuilder out, Random random, int depth) {
        out.append('{ name')
        random.nextInt(3).times { out.append(" a${it}: name") }
        if (depth > 1) {
            out.append(' child ')
            appendNode(out, random, depth - 1)
        }
        out.append(' }')
    }

    private static Logger observerLogger() {
        (Logger) org.slf4j.LoggerFactory.getLogger(ObserveOnlyLimits)
    }

    private static ListAppender<ILoggingEvent> captureObserved() {
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        observerLogger().addAppender(appender)
        appender
    }

    private static void detachObserved(ListAppender<ILoggingEvent> appender) {
        observerLogger().detachAppender(appender)
    }

    void "introspection is available by default"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        expect:
        executeQuery('{ __schema { queryType { name } } }').data.__schema.queryType.name == 'Query'
        executeQuery('{ __type(name: "Node") { name } }').data.__type.name == 'Node'
    }

    void "introspection that is turned off is rejected with an error, and __typename and other fields keep working"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.introspection': false])

        when:
        def schema = executeQuery('{ __schema { queryType { name } } }')
        def type = executeQuery('{ __type(name: "Node") { name } }')
        def typename = executeQuery('{ __typename hello }')

        then:
        schema.errors.size() == 1
        schema.data == null
        type.errors.size() == 1
        typename.errors.isEmpty()
        typename.data == [__typename: 'Query', hello: 'world']
    }

    void "introspection that is turned off also refuses a selection of only __typename below __schema or __type: #query"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.introspection': false])

        when:
        def result = executeQuery(query)

        then:
        result.errors*.toSpecification()*.extensions*.classification == ['IntrospectionDisabled']
        result.data == data

        where:
        query                                                             | data
        '{ __schema { __typename } }'                                     | null
        '{ __type(name: "Node") { __typename } }'                         | [__type: null]
        '{ __type(name: "Nothing") { __typename } }'                      | [__type: null]
        '{ hello found: __type(name: "Node") { __typename } }'            | [hello: 'world', found: null]
        '{ ...F } fragment F on Query { __type(name: "Node") { __typename } }' | [__type: null]
    }

    void "introspection that is turned off refuses them on a field that returns the query type, also from a cached document: #query"() {
        given:
        startContext(null, SPEC_NAME, ['micronaut.graphql.tools.protection.introspection': false, 'spec.nested-root': true])

        when:
        def results = [executeQuery(query), executeQuery(query)]

        then:
        results*.data == [data, data]
        results.each { assert it.errors*.path == (path == null ? [] : [path]) }
        results.each { assert it.errors*.toSpecification()*.extensions*.classification == (path == null ? [] : ['IntrospectionDisabled']) }

        where:
        query                                                  | data                                          | path
        '{ self { __schema { __typename } } hello }'           | [self: null, hello: 'world']                  | ['self', '__schema']
        '{ self { __type(name: "Query") { __typename } hello } }'   | [self: [__type: null, hello: 'world']]   | ['self', '__type']
        '{ self { __type(name: "Nothing") { __typename } hello } }' | [self: [__type: null, hello: 'world']]   | ['self', '__type']
        '{ __typename self { __typename hello } }'             | [__typename: 'Query', self: [__typename: 'Query', hello: 'world']] | null
    }

    void "a timeout answers a slow operation with an error and cancels it, so the later async fields do not run"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.timeout': '300ms'])

        when:
        ExecutionResult result = invokeAsync('{ first { second } }').block(java.time.Duration.ofSeconds(5))
        FIRST.complete(new First())

        then: 'the stage continues on the thread that completes it, so a later field has run by now if it was going to'
        result.data == null
        result.errors.size() == 1
        result.errors[0].extensions.code == 'EXECUTION_TIMEOUT'
        SECOND_CALLS.get() == 0
    }

    void "a stage that completes after the client has its timeout answer does not start a later field, even when the cancellation task has not run"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.timeout': '200ms',
                                         'micronaut.graphql.tools.execution.executor': 'held',
                                         'spec.held': 'true'])

        when:
        def future = invokeAsync('{ first { second } }').toFuture()
        HELD.take().run()
        def completion = HELD.take()
        def cancellation = HELD.take()
        completion.run()
        ExecutionResult result = future.get(5, TimeUnit.SECONDS)
        FIRST.complete(new First())
        int secondCallsBeforeCancellation = SECOND_CALLS.get()
        cancellation.run()

        then:
        result.errors[0].extensions.code == 'EXECUTION_TIMEOUT'
        secondCallsBeforeCancellation == 0
        SECOND_CALLS.get() == 0
    }

    void "an operation that finishes within the timeout is not affected"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.timeout': '5s'])

        when:
        ExecutionResult result = invokeAsync('{ hello }').block(java.time.Duration.ofSeconds(5))

        then:
        result.data == [hello: 'world']
        result.errors.isEmpty()
    }

    void "a time limit covers a synchronous @ExecuteOn body that is still running"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.timeout': '1s'])

        when:
        long start = System.nanoTime()
        ExecutionResult result = invoke('{ slowSync }')
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)

        then:
        result.errors[0].extensions.code == 'EXECUTION_TIMEOUT'
        millis < 3000
    }

    void "a time limit covers an asynchronous @ExecuteOn body that does not complete"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.timeout': '1s'])

        when:
        long start = System.nanoTime()
        ExecutionResult result = invoke('{ slowAsync }')
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)

        then:
        result.errors[0].extensions.code == 'EXECUTION_TIMEOUT'
        millis < 3000
    }

    void "an @ExecuteOn body that finishes within the time limit returns its data"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.timeout': '1s'])

        expect:
        invoke('{ fastHop }').data == [fastHop: 'quick']
    }

    void "without a timeout a slow operation waits"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        def future = invokeAsync('{ first { second } }').toFuture()
        Thread.sleep(300)

        then:
        !future.isDone()

        when:
        FIRST.complete(new First())
        ExecutionResult result = future.get(5, TimeUnit.SECONDS)

        then:
        result.data == [first: [second: 'ran']]
    }

    void "a timeout that is not positive fails the startup"() {
        when:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.timeout': '0s'])
        getGraphQLBean()
        applicationContext.getBean(GraphQLInvocation)

        then:
        def e = thrown(Exception)
        generateMessage(e).contains('timeout')
    }

    private static String generateMessage(Throwable e) {
        StringBuilder text = new StringBuilder()
        for (Throwable t = e; t != null; t = t.cause) {
            text.append(t.message).append(' ')
        }
        text.toString()
    }

    /** An executor that queues every task until the test takes it, so that the test decides the order of the timeout work. */
    static class HeldExecutor extends AbstractExecutorService {
        final BlockingQueue<Runnable> tasks = new LinkedBlockingQueue<>()

        Runnable take() {
            Runnable task = tasks.poll(5, TimeUnit.SECONDS)
            assert task != null: 'the executor of the operations got no task'
            task
        }

        @Override
        void execute(Runnable command) {
            tasks.add(command)
        }

        @Override
        void shutdown() {
        }

        @Override
        List<Runnable> shutdownNow() {
            []
        }

        @Override
        boolean isShutdown() {
            false
        }

        @Override
        boolean isTerminated() {
            false
        }

        @Override
        boolean awaitTermination(long timeout, TimeUnit unit) {
            true
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.held')
    @Factory
    static class HeldExecutors {
        @Bean
        @Singleton
        @Named('held')
        ExecutorService held() {
            HELD
        }
    }

    /** A schema of the application's own, with a field that returns the query type. */
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.nested-root')
    @Factory
    static class NestedRootSchema {
        @Singleton
        GraphQLSchema schema() {
            def types = new SchemaParser().parse('type Query { hello: String self: Query }')
            def wiring = RuntimeWiring.newRuntimeWiring()
                    .type('Query') { it.dataFetcher('hello') { 'world' }.dataFetcher('self') { [:] } }
                    .build()
            new SchemaGenerator().makeExecutableSchema(types, wiring)
        }
    }

    @GraphQLType
    static class Node {
        String name
        Node child
    }

    @GraphQLType
    static class First {
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        String hello() {
            'world'
        }

        Node node() {
            new Node(name: 'root', child: new Node(name: 'leaf', child: new Node(name: 'deep')))
        }

        CompletionStage<First> first() {
            FIRST
        }

        @ExecuteOn('io')
        CompletionStage<String> slowSync() {
            Thread.sleep(5000)
            CompletableFuture.completedFuture('done')
        }

        @ExecuteOn('io')
        CompletionStage<String> slowAsync() {
            new CompletableFuture<String>()
        }

        @ExecuteOn('io')
        CompletionStage<String> fastHop() {
            CompletableFuture.completedFuture('quick')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLTypeResolver(First)
    static class FirstFields {
        String second(First first) {
            SECOND_CALLS.incrementAndGet()
            'ran'
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    static class ParseCounter extends SimplePerformantInstrumentation {
        @Override
        InstrumentationContext<Document> beginParse(InstrumentationExecutionParameters parameters, InstrumentationState state) {
            PARSES.incrementAndGet()
            super.beginParse(parameters, state)
        }
    }
}
