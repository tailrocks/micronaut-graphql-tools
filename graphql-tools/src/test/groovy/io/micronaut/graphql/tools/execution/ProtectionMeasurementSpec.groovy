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
import graphql.ExecutionInput
import graphql.GraphQL
import graphql.analysis.FieldComplexityCalculator
import graphql.analysis.FieldComplexityEnvironment
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.language.OperationDefinition
import io.micronaut.context.annotation.Value
import io.micronaut.core.annotation.Order
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.execution.GraphQLProtectionListener
import io.micronaut.graphql.tools.execution.GraphQLProtectionMeasurement
import io.micronaut.graphql.tools.internal.protection.ObserveOnlyLimits
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import spock.lang.Unroll

import java.util.concurrent.CopyOnWriteArrayList

/**
 * How the depth and complexity limits count. The numbers are the ones of graphql-java's own instrumentations, read from the
 * observe-only log line, so the guide's statement about fragments is pinned against what the limits really do.
 */
class ProtectionMeasurementSpec extends AbstractSpec {

    static final String SPEC_NAME = 'ProtectionMeasurementSpec'

    static final List<List> MEASURED = new CopyOnWriteArrayList<>()
    static final List<List> REJECTED = new CopyOnWriteArrayList<>()
    static final List<String> LATE = new CopyOnWriteArrayList<>()

    void setup() {
        MEASURED.clear()
        REJECTED.clear()
        LATE.clear()
        Recorder.RAW.clear()
    }

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  node: Node
  nodes(first: Int): [Node!]!
}

type Node {
  name: String
  child: Node
}
"""

    @Unroll
    void "the limits count #description as depth #depth and complexity #complexity"() {
        given:
        startContext(SCHEMA, SPEC_NAME, observeEverything() + ['spec.listener': true])
        def appender = captureObserved()

        when:
        def result = executeQuery(query)

        then: 'graphql-java\'s own observe-only counting gives the numbers'
        result.errors.isEmpty()
        [measured(appender, 'depth'), measured(appender, 'complexity')] == [depth, complexity]

        and: 'the listener reports the same numbers'
        MEASURED*.drop(2) == [[depth, complexity]]

        cleanup:
        detachObserved(appender)

        where:
        description                              | query                                                                                | depth | complexity
        'a plain selection'                      | '{ node { name } }'                                                                  | 2     | 2
        'a fragment spread'                      | '{ node { ...F } } fragment F on Node { name }'                                      | 2     | 2
        'nested fragments'                       | '{ node { ...A } } fragment A on Node { child { ...B } } fragment B on Node { name }' | 3     | 3
        'an inline fragment'                     | '{ node { ... on Node { name } } }'                                                  | 2     | 2
        'a fragment spread under two fields'     | '{ node { ...F } nodes { name } } fragment F on Node { name }'                       | 2     | 4
        'the same field written three times'     | '{ node { name name name } }'                                                        | 2     | 4
        'aliases of one field'                   | '{ node { a: name b: name c: name } }'                                               | 2     | 4
        'a list field'                           | '{ nodes { name } }'                                                                 | 2     | 2
    }


    void "a listener is told the depth and complexity of every operation, with no limit set"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.listener': true])

        when:
        def named = executeQuery('query Books { node { child { name } } }')
        def anonymous = executeQuery('{ node { name } }')

        then:
        named.errors.isEmpty()
        anonymous.errors.isEmpty()
        MEASURED*.getAt(1) == ['Books', null]
        MEASURED*.drop(2) == [[3, 3], [2, 2]]
        MEASURED[0][0] instanceof ExecutionInput
        (MEASURED[0][0] as ExecutionInput).query == 'query Books { node { child { name } } }'
        REJECTED.isEmpty()
    }

    void "the measurement says that an operation is a mutation"() {
        given:
        startContext(SCHEMA + 'type Mutation { touch: String }', SPEC_NAME, ['spec.listener': true, 'spec.mutation': true])

        when:
        def result = executeQuery('mutation Touch { touch }')

        then:
        result.errors.isEmpty()
        Recorder.RAW*.operationType() == [OperationDefinition.Operation.MUTATION]
    }

    void "an operation that fails validation is not measured"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.listener': true])

        when:
        def result = executeQuery('{ nothing }')

        then:
        !result.errors.isEmpty()
        MEASURED.isEmpty()
    }

    void "an enforced limit rejects, the listener hears the limit and its value, and a rejected operation is measured too"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.listener'                            : true,
                                         'micronaut.graphql.tools.protection.max-depth'     : 3,
                                         'micronaut.graphql.tools.protection.max-complexity': 4])

        when:
        def within = executeQuery('query Within { node { child { name } } }')
        def deep = executeQuery('query Deep { node { child { child { name } } } }')
        def wide = executeQuery('query Wide { node { a: name b: name c: name d: name } }')

        then:
        within.errors.isEmpty()
        deep.errors.size() == 1
        wide.errors.size() == 1
        MEASURED*.getAt(1) == ['Within', 'Deep', 'Wide']
        MEASURED*.drop(2) == [[3, 3], [4, 4], [2, 5]]
        REJECTED*.drop(1) == [['Deep', 'max-depth', 3], ['Wide', 'max-complexity', 4]]
        (REJECTED[0][0] as ExecutionInput).query.startsWith('query Deep')
    }

    void "an observe-only limit is measured but never rejected"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.listener'                                       : true,
                                         'micronaut.graphql.tools.protection.max-depth'        : 3,
                                         'micronaut.graphql.tools.protection.max-depth-observe-only': true])

        when:
        def deep = executeQuery('query Deep { node { child { child { name } } } }')

        then:
        deep.errors.isEmpty()
        deep.data.node.child.child.name == 'deep'
        MEASURED*.drop(1) == [['Deep', 4, 4]]
        REJECTED.isEmpty()
    }

    void "every listener bean is called, and one that throws neither fails the operation nor stops a rejection"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.listener'                            : true,
                                         'spec.throwing'                            : true,
                                         'micronaut.graphql.tools.protection.max-depth': 2])

        when:
        def within = executeQuery('{ node { name } }')
        def deep = executeQuery('{ node { child { name } } }')

        then:
        within.errors.isEmpty()
        deep.errors.size() == 1
        deep.errors[0].message.toLowerCase().contains('depth')
        MEASURED.size() == 2
        REJECTED.size() == 1
        LATE.size() == 3
    }

    void "a complexity calculator bean weights the enforced limit"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.calculator'                              : true,
                                         'micronaut.graphql.tools.protection.max-complexity': 10])

        when:
        def small = executeQuery('{ nodes(first: 2) { name } }')
        def large = executeQuery('{ nodes(first: 20) { name } }')

        then: 'two items cost 1 + 2 * 1, twenty cost 1 + 20 * 1'
        small.errors.isEmpty()
        large.errors.size() == 1
        large.errors[0].message.contains('21')
    }

    void "without a calculator bean every field costs one"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.max-complexity': 10])

        expect:
        executeQuery('{ nodes(first: 20) { name } }').errors.isEmpty()
    }

    void "a complexity calculator bean weights the observe-only limit and the listener's numbers"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.calculator'                                       : true,
                                         'spec.listener'                                         : true,
                                         'micronaut.graphql.tools.protection.max-complexity'     : 10,
                                         'micronaut.graphql.tools.protection.max-complexity-observe-only': true])
        def appender = captureObserved()

        when:
        def result = executeQuery('query Page { nodes(first: 20) { name } }')

        then:
        result.errors.isEmpty()
        measured(appender, 'complexity') == 21
        MEASURED*.drop(1) == [['Page', 2, 21]]

        cleanup:
        detachObserved(appender)
    }

    void "the measurement says the limits, which of them it exceeds and whether they only observe, with #mode fragments"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.listener'                                        : true,
                                         'micronaut.graphql.tools.protection.count-fragments'    : mode,
                                         'micronaut.graphql.tools.protection.max-depth'          : 2,
                                         'micronaut.graphql.tools.protection.max-complexity'     : 3,
                                         'micronaut.graphql.tools.protection.max-depth-observe-only': true])

        when:
        def over = executeQuery('query Over { node { child { name } a: name } }')

        then: 'one call, although both limits are over'
        over.errors.size() == 1
        Recorder.RAW.size() == 1
        with(Recorder.RAW[0]) {
            operationName() == 'Over'
            operationType() == OperationDefinition.Operation.QUERY
            executionInput().query.startsWith('query Over')
            !toString().contains('query Over')
            [depth(), complexity()] == [3, 4]
            [maxDepth(), maxComplexity()] == [2, 3]
            depthExceeded() && complexityExceeded()
            depthObserveOnly() && !complexityObserveOnly()
        }

        where:
        mode << ['expanded', 'deduplicated']
    }

    void "a limit that is not set is not reported, and neither exceeded nor observe-only, with #mode fragments"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.listener'                                        : true,
                                         'micronaut.graphql.tools.protection.count-fragments'    : mode,
                                         'micronaut.graphql.tools.protection.max-depth-observe-only': true])

        when:
        def result = executeQuery('{ node { name } }')

        then:
        result.errors.isEmpty()
        with(Recorder.RAW[0]) {
            operationName() == null
            maxDepth() == null && maxComplexity() == null
            !depthExceeded() && !complexityExceeded()
            !depthObserveOnly() && !complexityObserveOnly()
        }

        where:
        mode << ['expanded', 'deduplicated']
    }

    void "a listener that throws a checked exception does not change the answer"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.listener': true, 'spec.checked': true])

        when:
        def result = executeQuery('{ node { name } }')

        then:
        result.errors.isEmpty()
        result.data == [node: [name: 'root']]
        MEASURED.size() == 1
    }

    @Unroll
    void "a listener that throws #failure.simpleName does not change the answer, and the listeners after it are called"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.listener': true, 'spec.error': failure.name])

        when:
        def result = executeQuery('{ node { name } }')

        then:
        result.errors.isEmpty()
        result.data == [node: [name: 'root']]
        MEASURED.size() == 1

        where:
        failure << [AssertionError, NoClassDefFoundError]
    }

    void "without a listener bean and with max-fragments 0 the library adds no instrumentation"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.protection.max-fragments': 0])

        expect:
        applicationContext.getBean(GraphQL).instrumentation.is(SimplePerformantInstrumentation.INSTANCE)
    }

    /**
     * KNOWN LIMITATION of {@code count-fragments: deduplicated}: graphql-java's traverser expands each fragment definition once per operation, so a later spread of
     * the same fragment under another parent adds nothing. The real depth and complexity are the second number of each pair
     * below. When this fails, graphql-java counts the later uses: update "Depth and complexity" in protection.adoc.
     * The undercount is the same on every graphql-java leg (checked on the floor, default and ceiling); the spec pins it on the default one.
     */
    @spock.lang.Requires({ System.getProperty('graphql.java.leg', 'default') == 'default' })
    @Unroll
    void "known limitation: #description is undercounted as depth #depth and complexity #complexity"() {
        given:
        startContext(SCHEMA, SPEC_NAME, observeEverything() +
                ['spec.listener': true, 'micronaut.graphql.tools.protection.count-fragments': 'deduplicated'])
        def appender = captureObserved()

        when:
        def result = executeQuery(query)

        then:
        result.errors.isEmpty()
        [measured(appender, 'depth'), measured(appender, 'complexity')] == [depth, complexity]
        MEASURED*.drop(2) == [[depth, complexity]]

        cleanup:
        detachObserved(appender)

        where:
        description                                  | query                                                                | depth | complexity
        'a fragment reused under a different parent' | '{ node { ...F child { ...F } } } fragment F on Node { name }'       | 2     | 3
        'two aliases with the same fragment'         | '{ a: node { ...F } b: node { ...F } } fragment F on Node { name }'  | 2     | 3
    }

    void "a negative complexity, which only an overflowing calculator produces, is reported to the listener as 0"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.listener': true, 'spec.negative-calculator': true])

        when:
        def result = executeQuery('query Negative { node { name } }')

        then:
        result.errors.isEmpty()
        MEASURED*.drop(1) == [['Negative', 2, 0]]
    }

    void "a calculator cannot be overflowed by a huge page size, and a negative one never lowers the cost"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.calculator'                              : true,
                                         'micronaut.graphql.tools.protection.max-complexity': 10])

        when:
        def huge = executeQuery('{ nodes(first: 2147483647) { name } }')
        def twoHuge = executeQuery('{ a: nodes(first: 2147483647) { name } b: nodes(first: 2147483647) { name } }')
        def negative = executeQuery('{ nodes(first: -1000000) { name } node { a: name b: name c: name d: name e: name f: name g: name h: name i: name } }')

        then: 'the cost is capped, not wrapped, so the limit rejects each of them'
        huge.errors.size() == 1
        huge.errors[0].message.toLowerCase().contains('complexity')
        twoHuge.errors.size() == 1
        negative.errors.size() == 1
    }

    @Unroll
    void "__typename is counted for #description as depth #depth and complexity #complexity"() {
        given:
        startContext(SCHEMA, SPEC_NAME, observeEverything() + ['spec.listener': true])
        def appender = captureObserved()

        when:
        def result = executeQuery(query)

        then:
        result.errors.isEmpty()
        [measured(appender, 'depth'), measured(appender, 'complexity')] == [depth, complexity]
        MEASURED*.drop(2) == [[depth, complexity]]

        cleanup:
        detachObserved(appender)

        where:
        description                       | query                                    | depth | complexity
        'a field at the root'             | '{ __typename node { name } }'           | 2     | 2
        'a field below a field'          | '{ node { child { __typename } } }'      | 3     | 2
        'a field next to a field'         | '{ node { name __typename } }'           | 2     | 2
    }

    void "a failure of the measurement is logged with its stack trace once, and not again within a minute"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.listener': true, 'spec.failing-calculator': true])
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        def logger = (Logger) org.slf4j.LoggerFactory.getLogger('io.micronaut.graphql.tools.internal.protection.ProtectionListeners')
        logger.addAppender(appender)

        when:
        def results = (1..3).collect { executeQuery('{ node { name } }') }

        then: 'the operations run, the listener gets no complexity, and the failure is logged once, with its stack trace'
        results.every { it.errors.isEmpty() }
        MEASURED*.drop(2) == [[2, null]] * 3
        appender.list.size() == 1
        appender.list[0].throwableProxy.message == 'broken calculator'

        cleanup:
        logger.detachAppender(appender)
    }

    private static Map observeEverything() {
        ['micronaut.graphql.tools.protection.max-depth'                  : 1,
         'micronaut.graphql.tools.protection.max-depth-observe-only'     : true,
         'micronaut.graphql.tools.protection.max-complexity'             : 1,
         'micronaut.graphql.tools.protection.max-complexity-observe-only': true]
    }

    private static int measured(ListAppender<ILoggingEvent> appender, String limit) {
        def matches = appender.list*.formattedMessage.collect { (it =~ /measured ${limit} (\d+)/) }.findAll { it.find() }
        assert matches.size() == 1: appender.list*.formattedMessage
        matches[0].group(1) as int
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

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.listener')
    static class Recorder implements GraphQLProtectionListener {
        static final List<GraphQLProtectionMeasurement> RAW = new CopyOnWriteArrayList<>()

        @Override
        void onMeasured(GraphQLProtectionMeasurement measurement) {
            RAW << measurement
            def input = measurement.executionInput()
            MEASURED << [input, measurement.operationName(), measurement.depth(), measurement.complexity()]
            LATE << 'measured'
            if (measurement.depthExceeded() && !measurement.depthObserveOnly()) {
                REJECTED << [input, measurement.operationName(), 'max-depth', measurement.maxDepth()]
                LATE << 'rejected'
            }
            if (measurement.complexityExceeded() && !measurement.complexityObserveOnly()) {
                REJECTED << [input, measurement.operationName(), 'max-complexity', measurement.maxComplexity()]
                LATE << 'rejected'
            }
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.throwing')
    static class Throwing implements GraphQLProtectionListener {
        @Override
        void onMeasured(GraphQLProtectionMeasurement measurement) {
            throw new IllegalStateException('broken listener')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.checked')
    static class ThrowingChecked implements GraphQLProtectionListener {
        @Override
        void onMeasured(GraphQLProtectionMeasurement measurement) {
            throw new IOException('broken listener')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.calculator')
    static class ListWeights implements FieldComplexityCalculator {
        // graphql-java adds the costs of siblings in an int, so one field's cost is capped well below Integer.MAX_VALUE
        static final int MAX_FIELD_COST = 1 << 20

        @Override
        int calculate(FieldComplexityEnvironment environment, int childComplexity) {
            Object first = environment.arguments.get('first')
            long size = first instanceof Integer ? Math.max((int) first, 0) : 1
            (int) Math.max(0L, Math.min(1L + size * childComplexity, MAX_FIELD_COST))
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.failing-calculator')
    static class FailingCalculator implements FieldComplexityCalculator {
        @Override
        int calculate(FieldComplexityEnvironment environment, int childComplexity) {
            throw new IllegalStateException('broken calculator')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.negative-calculator')
    static class NegativeCalculator implements FieldComplexityCalculator {
        @Override
        int calculate(FieldComplexityEnvironment environment, int childComplexity) {
            -5
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.mutation')
    @GraphQLRootResolver
    static class Mutation {
        String touch() {
            'touched'
        }
    }

    @Singleton
    @Order(-100)
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.error')
    static class ThrowingError implements GraphQLProtectionListener {
        @Value('${spec.error}')
        String failure

        @Override
        void onMeasured(GraphQLProtectionMeasurement measurement) {
            throw failure == NoClassDefFoundError.name ? new NoClassDefFoundError('broken listener')
                    : new AssertionError((Object) 'broken listener')
        }
    }

    @GraphQLType
    static class Node {
        String name
        Node child
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        Node node() {
            new Node(name: 'root', child: new Node(name: 'leaf', child: new Node(name: 'deep')))
        }

        List<Node> nodes(Integer first) {
            [node()]
        }
    }
}
