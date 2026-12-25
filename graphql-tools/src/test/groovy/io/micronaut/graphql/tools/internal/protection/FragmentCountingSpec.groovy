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
package io.micronaut.graphql.tools.internal.protection

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import graphql.analysis.FieldComplexityCalculator
import graphql.analysis.FieldComplexityEnvironment
import graphql.analysis.QueryComplexityCalculator
import graphql.analysis.QueryTraverser
import graphql.execution.CoercedVariables
import graphql.language.Document
import graphql.language.FragmentDefinition
import graphql.language.OperationDefinition
import graphql.parser.Parser
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.execution.GraphQLProtectionListener
import io.micronaut.graphql.tools.execution.GraphQLProtectionMeasurement
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.slf4j.LoggerFactory
import spock.lang.Timeout

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * {@code protection.count-fragments}: how the depth and complexity limits count a fragment that is spread more than once.
 * {@code deduplicated} is graphql-java's own counting, and {@code expanded} counts every spread where it stands, which is what
 * graphql-java counts for the same operation with each spread replaced by the fields of its fragment.
 */
class FragmentCountingSpec extends AbstractSpec {

    static final String SPEC_NAME = 'FragmentCountingSpec'

    static final String PROTECTION = 'micronaut.graphql.tools.protection.'

    static final AtomicInteger RESOLVED = new AtomicInteger()

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  ping: String
  node: Node
  top(n: Int! = 3): String
}

type Node {
  name: String
  child: Node
}
"""

    static final String FRAGMENT_F = ' fragment F on Node { name }'

    void "#mode counts #shape as depth #depth and complexity #complexity"() {
        given:
        startContext(SCHEMA, SPEC_NAME, observed(mode))

        expect:
        measured(query, [:]) == [depth, complexity]

        where:
        shape                                  | mode           | query                                                        || depth | complexity
        'a fragment used once'                 | 'deduplicated' | '{ node { ...F } }' + FRAGMENT_F                             || 2     | 2
        'a fragment used once'                 | 'expanded'     | '{ node { ...F } }' + FRAGMENT_F                             || 2     | 2
        'two aliases with the same fragment'   | 'deduplicated' | '{ a: node { ...F } b: node { ...F } }' + FRAGMENT_F         || 2     | 3
        'two aliases with the same fragment'   | 'expanded'     | '{ a: node { ...F } b: node { ...F } }' + FRAGMENT_F         || 2     | 4
        'a fragment reused under a child'      | 'deduplicated' | '{ node { ...F child { ...F } } }' + FRAGMENT_F              || 2     | 3
        'a fragment reused under a child'      | 'expanded'     | '{ node { ...F child { ...F } } }' + FRAGMENT_F              || 3     | 4
        'a fragment spread twice in one place' | 'deduplicated' | '{ node { ...F ...F } }' + FRAGMENT_F                        || 2     | 2
        'a fragment spread twice in one place' | 'expanded'     | '{ node { ...F ...F } }' + FRAGMENT_F                        || 2     | 3
        'a deeper second use'                  | 'deduplicated' | '{ node { ...F child { child { child { ...F } } } } } fragment F on Node { child { child { name } } }' || 4 | 7
        'a deeper second use'                  | 'expanded'     | '{ node { ...F child { child { child { ...F } } } } } fragment F on Node { child { child { name } } }' || 7 | 10
    }

    void "an enforced #limit limit of #max #outcome #shape when fragments are #mode"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + limit): max, (PROTECTION + 'count-fragments'): mode])
        RESOLVED.set(0)

        when:
        def result = invoke(query)

        then:
        result.errors*.message == errors
        result.errors*.errorType*.toString() == errors.collect { 'ExecutionAborted' }
        (RESOLVED.get() == 0) == !errors.isEmpty()
        (result.data == null) == !errors.isEmpty()

        where:
        limit            | max | mode           | shape                        | query                                                || errors
        'max-complexity' | 4   | 'expanded'     | 'two aliases, at the limit'  | '{ a: node { ...F } b: node { ...F } }' + FRAGMENT_F || []
        'max-complexity' | 3   | 'expanded'     | 'two aliases, over it'       | '{ a: node { ...F } b: node { ...F } }' + FRAGMENT_F || ['maximum query complexity exceeded 4 > 3']
        'max-complexity' | 3   | 'deduplicated' | 'two aliases'                | '{ a: node { ...F } b: node { ...F } }' + FRAGMENT_F || []
        'max-depth'      | 3   | 'expanded'     | 'a reuse, at the limit'      | '{ node { ...F child { ...F } } }' + FRAGMENT_F      || []
        'max-depth'      | 2   | 'expanded'     | 'a reuse, over it'           | '{ node { ...F child { ...F } } }' + FRAGMENT_F      || ['maximum query depth exceeded 3 > 2']
        'max-depth'      | 2   | 'deduplicated' | 'a reuse'                    | '{ node { ...F child { ...F } } }' + FRAGMENT_F      || []

        outcome = errors.isEmpty() ? 'runs' : 'rejects'
    }

    void "without the setting, every spread counts"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + 'max-complexity'): 3])

        expect:
        invoke('{ a: node { ...F } b: node { ...F } }' + FRAGMENT_F).errors*.message == ['maximum query complexity exceeded 4 > 3']
    }

    void "a listener hears the numbers of the limits when fragments are #mode"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + 'count-fragments'): mode, 'spec.listener': 'true',
                                         (PROTECTION + 'max-depth'): 2, (PROTECTION + 'max-complexity'): 100])
        Listener.HEARD.clear()

        when:
        def result = invoke('{ node { ...F child { ...F } } }' + FRAGMENT_F)

        then:
        result.errors.size() == rejections.size()
        Listener.HEARD == [[depth, complexity]] + rejections

        where:
        mode           || depth | complexity | rejections
        'deduplicated' || 2     | 3          | []
        'expanded'     || 3     | 4          | [['max-depth', 2]]
    }

    void "a calculator runs once for each field of a fragment definition, and weighs every spread"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + 'max-complexity'): 6, 'spec.weights': 'true'])
        Weights.CALLS.set(0)

        when: 'a child weighs 1 and three times its children'
        def result = invoke('{ a: node { ...C } b: node { ...C } } fragment C on Node { child { name } }')

        then: '2 * (1 + 1 + 3 * 1), from four calls: two in the fragment and one for each node'
        result.errors*.message == ['maximum query complexity exceeded 10 > 6']
        Weights.CALLS.get() == 4
    }

    void "on random documents, a calculator weighs as graphql-java weighs the document with every spread written out"() {
        given:
        startContext(SCHEMA, SPEC_NAME, observed('expanded') + ['spec.weights': 'true'])
        def schema = graphQLBean.graphQLSchema
        def weights = applicationContext.getBean(Weights)
        def random = new Random(1830)
        def differences = []

        when:
        500.times {
            def generated = RandomDocument.generate(random)
            def variables = [t: true, f: false]
            def measured = measured(generated.text, variables)
            def reference = graphqlJava(schema, generated.expanded, variables, weights)
            if (measured != reference) {
                differences << [generated.text, measured, reference]
            }
        }

        then:
        differences.isEmpty()
    }

    void "with both limits over, expanded fragments report the depth limit first"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + 'max-depth'): 1, (PROTECTION + 'max-complexity'): 1,
                                         (PROTECTION + 'count-fragments'): 'expanded'])

        expect:
        invoke('{ node { name } }').errors*.message == ['maximum query depth exceeded 2 > 1']
    }

    void "an observe-only limit with expanded fragments lets an operation run and logs its number"() {
        given:
        startContext(SCHEMA, SPEC_NAME, observed('expanded'))
        def appender = capture()

        when:
        def result = invoke('query Twice { a: node { ...F } b: node { ...F } }' + FRAGMENT_F)

        then:
        result.errors.isEmpty()
        result.data == [a: [name: 'n'], b: [name: 'n']]
        appender.list*.formattedMessage.sort() == [
                'GraphQL operation Twice measured complexity 4 over the max-complexity limit 1; observe-only, so it runs',
                'GraphQL operation Twice measured depth 2 over the max-depth limit 1; observe-only, so it runs']

        cleanup:
        detach(appender)
    }

    void "the observe-only line of expanded fragments cuts an operation name of more than 256 characters"() {
        given:
        startContext(SCHEMA, SPEC_NAME, observed('expanded'))
        def appender = capture()

        when:
        invoke("query ${'n' * 300} { node { name } }")

        then:
        appender.list.size() == 2
        appender.list*.formattedMessage.every { it.contains('n' * 256 + ' measured') && !it.contains('n' * 257) }

        cleanup:
        detach(appender)
    }

    void "with expanded fragments the limits measure an operation with a null argument, and the field reports it"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + 'max-depth'): 5, (PROTECTION + 'max-complexity'): 5,
                                         (PROTECTION + 'count-fragments'): 'expanded'])

        when:
        def result = invoke('query Q($n: Int) { ping top(n: $n) }', [n: null])

        then:
        result.data == [ping: 'pong', top: null]
        result.errors*.errorType*.toString() != ['ExecutionAborted']
        result.errors.size() == 1
    }

    void "on random documents, #mode counts as graphql-java counts #oracle"() {
        given:
        startContext(SCHEMA, SPEC_NAME, observed(mode))
        def schema = graphQLBean.graphQLSchema
        def random = new Random(1822)
        def differences = []
        int reusing = 0

        when:
        500.times {
            def generated = RandomDocument.generate(random)
            def variables = [t: true, f: false]
            def measured = measured(generated.text, variables)
            def reference = graphqlJava(schema, mode == 'expanded' ? generated.expanded : generated.text, variables)
            if (generated.reuses) {
                reusing++
            }
            if (measured != reference) {
                differences << [generated.text, measured, reference]
            }
        }

        then:
        differences.isEmpty()
        reusing > 100

        where:
        mode           | oracle
        'deduplicated' | 'the document'
        'expanded'     | 'the document with every spread written out'
    }

    @Timeout(10)
    void "a total above the largest int stops at the largest int"() {
        given:
        def text = new StringBuilder('{ node { ...F0 } }')
        40.times { text << " fragment F$it on Node { a: child { ...F${it + 1} } b: child { ...F${it + 1} } }" }
        text << ' fragment F40 on Node { name }'

        when:
        def size = count(text.toString())

        then:
        size.depth() == 42
        size.complexity() == Integer.MAX_VALUE
    }

    void "fragments that spread other fragments are counted to the last one"() {
        given: 'as many fragments as fit in the 15000 tokens that graphql-java accepts in an operation'
        int length = 1800
        def text = new StringBuilder('{ node { ...F0 } }')
        length.times { text << " fragment F$it on Node { ...F${it + 1} }" }
        text << " fragment F$length on Node { name }"
        def document = Parser.parse(text.toString())
        def size = new AtomicReference()
        def failure = new AtomicReference()

        when: 'on a thread with a small stack'
        def thread = new Thread(null, {
            try {
                size.set(counter(document))
            } catch (Throwable e) {
                failure.set(e)
            }
        }, 'small-stack', 128 * 1024)
        thread.start()
        thread.join()

        then:
        failure.get() == null
        size.get().depth() == 2
        size.get().complexity() == 2
    }

    void "nested fragments run, and are rejected, over the application"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + 'max-complexity'): 2, (PROTECTION + 'count-fragments'): 'expanded',
                                         (PROTECTION + 'max-fragments'): 0])
        int length = 200
        def text = new StringBuilder()
        length.times { text << " fragment F$it on Node { ...F${it + 1} }" }
        text << " fragment F$length on Node { name }"

        expect:
        invoke('{ node { ...F0 } }' + text).errors.isEmpty()
        invoke('{ a: node { ...F0 } b: node { ...F0 } }' + text).errors*.message == ['maximum query complexity exceeded 4 > 2']
    }

    private static SelectionCounter.Size count(String query) {
        counter(Parser.parse(query))
    }

    private static SelectionCounter.Size counter(Document document) {
        def fragments = document.getDefinitionsOfType(FragmentDefinition).collectEntries { [(it.name): it] }
        new SelectionCounter(fragments, [:]).count(document.getDefinitionsOfType(OperationDefinition)[0].selectionSet)
    }

    private static Map observed(String mode) {
        [(PROTECTION + 'count-fragments')             : mode,
         (PROTECTION + 'max-depth')                   : 1,
         (PROTECTION + 'max-depth-observe-only')      : true,
         (PROTECTION + 'max-complexity')              : 1,
         (PROTECTION + 'max-complexity-observe-only') : true]
    }

    /** The depth and the complexity that the two observe-only limits of 1 log for an operation that runs. */
    private List<Integer> measured(String query, Map variables) {
        def appender = capture()
        try {
            def result = invoke(query, variables)
            assert result.errors.isEmpty(): query
            ['depth', 'complexity'].collect { measure ->
                def matches = appender.list*.formattedMessage.collect { (it =~ /measured $measure (\d+)/) }.findAll { it.find() }
                assert matches.size() == 1: query
                matches[0].group(1) as int
            }
        } finally {
            detach(appender)
        }
    }

    private static List<Integer> graphqlJava(def schema, String query, Map variables,
                                             FieldComplexityCalculator calculator = { environment, child -> 1 + child }) {
        def document = Parser.parse(query)
        def coerced = CoercedVariables.of(variables)
        def traverser = QueryTraverser.newQueryTraverser().schema(schema).document(document).coercedVariables(coerced).build()
        int depth = traverser.reducePreOrder({ environment, deepest ->
            int length = 1
            for (def parent = environment.parentEnvironment; parent != null; parent = parent.parentEnvironment) {
                length++
            }
            Math.max(length, deepest as int)
        }, 0)
        int complexity = QueryComplexityCalculator.newCalculator().schema(schema).document(document).variables(coerced)
                .fieldComplexityCalculator(calculator).build().calculate()
        [depth, complexity]
    }

    private static ListAppender<ILoggingEvent> capture() {
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        ((Logger) LoggerFactory.getLogger(ObserveOnlyLimits)).addAppender(appender)
        appender
    }

    private static void detach(ListAppender<ILoggingEvent> appender) {
        ((Logger) LoggerFactory.getLogger(ObserveOnlyLimits)).detachAppender(appender)
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'FragmentCountingSpec')
    @Requires(property = 'spec.listener', value = 'true')
    static class Listener implements GraphQLProtectionListener {
        static final List HEARD = Collections.synchronizedList([])

        @Override
        void onMeasured(GraphQLProtectionMeasurement measurement) {
            HEARD << [measurement.depth(), measurement.complexity()]
            if (measurement.depthExceeded() && !measurement.depthObserveOnly()) {
                HEARD << ['max-depth', measurement.maxDepth()]
            }
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'FragmentCountingSpec')
    @Requires(property = 'spec.weights', value = 'true')
    static class Weights implements FieldComplexityCalculator {
        static final AtomicInteger CALLS = new AtomicInteger()

        @Override
        int calculate(FieldComplexityEnvironment environment, int childComplexity) {
            CALLS.incrementAndGet()
            environment.field.name == 'child' ? 1 + 3 * childComplexity : 1 + childComplexity
        }
    }

    @GraphQLType
    static class Node {
        String getName() {
            'n'
        }

        Node getChild() {
            new Node()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'FragmentCountingSpec')
    @GraphQLRootResolver
    static class Query {
        String ping() {
            RESOLVED.incrementAndGet()
            'pong'
        }

        Node node() {
            RESOLVED.incrementAndGet()
            new Node()
        }

        String top(int n) {
            "top $n"
        }
    }

    /**
     * A valid random operation with fragments, {@code @skip}, {@code @include} and {@code __typename}, together with the same
     * operation with every spread written out as an inline fragment with the directives of the spread.
     */
    static class RandomDocument {
        static final int FRAGMENTS = 5

        String text
        String expanded
        boolean reuses

        static RandomDocument generate(Random random) {
            int[] alias = [0]
            List<List> bodies = (0..<FRAGMENTS).collect { selections(random, 1, it + 1, alias) }
            List root = [['ping', ' @include(if: $t) @skip(if: $f)', null, null],
                         ['node', '', null, [['name', '', null, null]] + selections(random, 1, 0, alias)]]
            def used = [:]
            def expanded = write(root, bodies, used, true)
            def operation = 'query Q($t: Boolean!, $f: Boolean!) '
            def text = new StringBuilder(operation).append(write(root, bodies, [:], false))
            used.keySet().sort().each { text.append(' fragment F').append(it).append(' on Node ').append(write(bodies[it], bodies, [:], false)) }
            new RandomDocument(text: text.toString(), expanded: operation + expanded, reuses: used.values().any { it > 1 })
        }

        /** A selection is [field or "..." or "...F", directives, fragment number, nested selections]. */
        private static List selections(Random random, int level, int from, int[] alias) {
            (0..random.nextInt(3)).collect {
                def directives = ['', '', '', ' @include(if: $t)', ' @include(if: $f)', ' @skip(if: $t)', ' @skip(if: false)'][random.nextInt(7)]
                int kind = random.nextInt(6)
                if (kind == 0 && level < 4) {
                    ["a${alias[0]++}: child", directives, null, selections(random, level + 1, from, alias)]
                } else if (kind == 1 && level < 4) {
                    ['... on Node', directives, null, selections(random, level + 1, from, alias)]
                } else if (kind >= 2 && kind <= 3 && from < FRAGMENTS) {
                    ['...F', directives, from + random.nextInt(FRAGMENTS - from), null]
                } else if (kind == 4) {
                    ['__typename', directives, null, null]
                } else {
                    ['name', directives, null, null]
                }
            }
        }

        private static String write(List selections, List<List> bodies, Map used, boolean writeOut) {
            def out = new StringBuilder('{ ')
            selections.each { name, directives, fragment, nested ->
                if (fragment != null) {
                    used[fragment] = (used[fragment] ?: 0) + 1
                    if (writeOut) {
                        out << '... on Node' << directives << ' ' << write(bodies[fragment], bodies, used, true)
                    } else {
                        out << '...F' << fragment << directives
                        // mark what this fragment reaches
                        write(bodies[fragment], bodies, used, false)
                    }
                } else {
                    out << name << directives
                    if (nested != null) {
                        out << ' ' << write(nested, bodies, used, writeOut)
                    }
                }
                out << ' '
            }
            out << '}'
            out.toString()
        }
    }
}
