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
package io.micronaut.graphql.tools.security

import graphql.ExecutionInput
import graphql.ExecutionResult
import graphql.GraphQL
import graphql.GraphQLContext
import graphql.execution.AbortExecutionException
import graphql.execution.instrumentation.Instrumentation
import graphql.language.OperationDefinition
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import jakarta.inject.Singleton
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import spock.lang.Specification
import spock.lang.Timeout

import java.util.concurrent.atomic.AtomicInteger

/** The fields of the query type that a client selects below another field, as the root fields hook sees them. */
class NestedRootFieldsSpec extends Specification {

    static final String SPEC_NAME = 'NestedRootFieldsSpec'
    static final String PLAIN = 'NestedRootFieldsSpec.plain'

    static final AtomicInteger BLOCKED = new AtomicInteger()
    static final AtomicInteger TOUCHED = new AtomicInteger()

    static final String SCHEMA = '''
schema { query: Query mutation: Mutation subscription: Subscription }
type Query implements Node { id: ID! open: String blocked: String self: Query node: Node any: Any payload: Payload }
type Mutation { touch: Payload }
type Subscription { ticks: Payload }
interface Node { id: ID! }
union Any = Query | Item
type Item implements Node { id: ID! name: String }
type Payload { query: Query item: Item }
'''

    static final String PLAIN_SCHEMA = '''
type Query { open: String payload: Plain }
type Mutation { touch: Plain }
type Plain { item: Leaf }
type Leaf { name: String blocked: String }
'''

    private static ApplicationContext start(String spec, String schema) {
        BLOCKED.set(0)
        TOUCHED.set(0)
        TypeDefinitionRegistry registry = new SchemaParser().parse(schema)
        ApplicationContext.builder(['spec.name': spec, 'spec.hook': 'nested'], 'test').singletons(registry).start()
    }

    // Newer graphql-java refuses a document that expands to this many fields by itself. Without that limit, every
    // graphql-java version gets as far as the walk of the hook.
    private static Map<String, Object> withoutFieldCountLimit() {
        try {
            Class<?> limits = Class.forName('graphql.validation.QueryComplexityLimits')
            return [(limits.KEY): limits.NONE]
        } catch (ClassNotFoundException ignored) {
            return [:]
        }
    }

    private static ExecutionResult run(ApplicationContext context, String document) {
        context.getBean(GraphQL).execute(ExecutionInput.newExecutionInput().query(document).build())
    }

    private static List<List> calls(ApplicationContext context) {
        context.getBean(RecordingHook).calls
    }

    void "a refused field of the query type is not fetched where it is nested: #document"() {
        given:
        def context = start(SPEC_NAME, SCHEMA)

        when:
        def result = run(context, document)

        then:
        result.errors*.message == ['blocked is refused']
        result.getData() == null
        BLOCKED.get() == 0
        TOUCHED.get() == 0
        calls(context) == expected

        cleanup:
        context?.close()

        where:
        document                                                                                    | expected
        '{ self { blocked } }'                                                                      | [['QUERY', ['self', 'blocked']]]
        '{ payload { query { self { x: blocked } } } }'                                             | [['QUERY', ['payload', 'self', 'blocked']]]
        '{ node { ... on Query { blocked } } }'                                                     | [['QUERY', ['node', 'blocked']]]
        '{ node { id ... on Node { ... on Query { blocked } } } }'                                  | [['QUERY', ['node', 'id', 'blocked']]]
        '{ any { ... on Query { blocked } } }'                                                      | [['QUERY', ['any', 'blocked']]]
        '{ self { ... { blocked } } }'                                                              | [['QUERY', ['self', 'blocked']]]
        '{ self { ...F } } fragment F on Query { blocked }'                                         | [['QUERY', ['self', 'blocked']]]
        '{ self { ...F } payload { query { ...F } } } fragment F on Query { blocked }'              | [['QUERY', ['self', 'blocked', 'payload']]]
        'mutation { touch { query { blocked } } }'                                                  | [['MUTATION', ['touch']], ['QUERY', ['blocked']]]
        'mutation { touch { query { self { blocked } } } }'                                         | [['MUTATION', ['touch']], ['QUERY', ['self', 'blocked']]]
        'subscription { ticks { query { blocked } } }'                                              | [['SUBSCRIPTION', ['ticks']], ['QUERY', ['blocked']]]
    }

    void "an allowed operation runs, and only a field that can be one of the query type is named: #document"() {
        given:
        def context = start(SPEC_NAME, SCHEMA)

        when:
        def result = run(context, document)

        then:
        result.errors.isEmpty()
        result.getData() == data
        calls(context) == expected

        cleanup:
        context?.close()

        where:
        document                                                   | data                                    | expected
        '{ open self { open } }'                                   | [open: 'open', self: [open: 'open']]    | [['QUERY', ['open', 'self']]]
        '{ node { id } }'                                          | [node: [id: 'root']]                    | [['QUERY', ['node', 'id']]]
        '{ node { ... on Item { name } } }'                        | [node: [:]]                             | [['QUERY', ['node']]]
        '{ self { __typename open } }'                             | [self: [__typename: 'Query', open: 'open']] | [['QUERY', ['self', 'open']]]
        '{ any { ... on Item { name } ... on Query { open } } }'   | [any: [open: 'open']]                   | [['QUERY', ['any', 'open']]]
        'mutation { touch { query { open } } }'                    | [touch: [query: [open: 'open']]]        | [['MUTATION', ['touch']], ['QUERY', ['open']]]
        'mutation { touch { item { name } } }'                     | [touch: [item: [name: 'item']]]         | [['MUTATION', ['touch']]]
    }

    void "a schema without a field that leads to the query type gets the calls for its root fields only: #document"() {
        given:
        def context = start(PLAIN, PLAIN_SCHEMA)

        when:
        def result = run(context, document)

        then:
        result.errors.isEmpty()
        calls(context) == expected

        cleanup:
        context?.close()

        where:
        document                                                    | expected
        '{ open payload { item { name blocked } } }'                | [['QUERY', ['open', 'payload']]]
        'mutation { touch { item { blocked } } }'                   | [['MUTATION', ['touch']]]
        '{ ...F } fragment F on Query { payload { item { name } } }' | [['QUERY', ['payload']]]
    }

    void "the schema of the execution decides, also after another schema was executed"() {
        given:
        def context = start(SPEC_NAME, SCHEMA)
        def instrumentation = context.getBeansOfType(Instrumentation).find { it.class.simpleName == 'RootFieldsInstrumentation' }
        def graphQl = { String sdl ->
            GraphQL.newGraphQL(new SchemaGenerator().makeExecutableSchema(new SchemaParser().parse(sdl),
                    RuntimeWiring.newRuntimeWiring().build())).instrumentation(instrumentation).build()
        }
        def flat = graphQl('type Query { a: A } type A { b: String }')
        def nested = graphQl('type Query { a: A } type A { b: Query }')

        when:
        flat.execute('{ a { b } }')
        nested.execute('{ a { b { a { b { __typename } } } } }')
        flat.execute('{ a { b } }')

        then:
        calls(context) == [['QUERY', ['a']], ['QUERY', ['a']], ['QUERY', ['a']]]

        when:
        calls(context).clear()
        nested.execute('{ a { b { x: a { __typename } __type(name: "A") { name } } } }')

        then:
        calls(context) == [['QUERY', ['a', '__type']]]

        cleanup:
        context?.close()
    }

    @Timeout(60)
    void "fragments that expand to very many places are walked once each"() {
        given:
        def context = start(SPEC_NAME, SCHEMA)
        int depth = 30
        String fragments = (0..<depth).collect { "fragment F${it} on Query { a: self { ...F${it + 1} } b: self { ...F${it + 1} } }" }
                .join(' ')

        when:
        def result = context.getBean(GraphQL).execute(ExecutionInput.newExecutionInput()
                .query("{ ...F0 } ${fragments} fragment F${depth} on Query { blocked }")
                .graphQLContext(withoutFieldCountLimit())
                .build())

        then:
        result.errors*.message == ['blocked is refused']
        calls(context) == [['QUERY', ['self', 'blocked']]]

        cleanup:
        context?.close()
    }

    @Singleton
    @Requires(property = 'spec.hook', value = 'nested')
    static class RecordingHook implements GraphQLRootFieldsHook {
        final List<List> calls = Collections.synchronizedList([])

        @Override
        void onRootFields(OperationDefinition.Operation operation, List<String> rootFields, GraphQLContext context) {
            calls.add([operation.name(), new ArrayList<String>(rootFields)])
            if (rootFields.contains('blocked')) {
                throw new AbortExecutionException('blocked is refused')
            }
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Roots {
        String id() {
            'root'
        }

        String open() {
            'open'
        }

        String blocked() {
            BLOCKED.incrementAndGet()
            'blocked'
        }

        Object self() {
            new Object()
        }

        Node node() {
            new QueryMember()
        }

        Any any() {
            new QueryMember()
        }

        PayloadView payload() {
            new PayloadView()
        }

        PayloadView touch() {
            TOUCHED.incrementAndGet()
            new PayloadView()
        }

        Publisher<PayloadView> ticks() {
            Flux.just(new PayloadView())
        }
    }

    @Factory
    @Requires(property = 'spec.name', value = SPEC_NAME)
    static class Dictionary {
        @Bean
        @Singleton
        GraphQLSchemaMappingDictionaryCustomizer members() {
            return { dictionary -> dictionary.registerType('Query', QueryMember).registerType('Item', ItemView) }
        }
    }

    static interface Node {
    }

    static interface Any {
    }

    static class QueryMember implements Node, Any {
    }

    @Introspected
    static class ItemView implements Node, Any {
        String id = '1'
        String name = 'item'
    }

    @Introspected
    static class PayloadView {
        Object query = new Object()
        ItemView item = new ItemView()
    }

    @Singleton
    @Requires(property = 'spec.name', value = PLAIN)
    @GraphQLRootResolver
    static class PlainRoots {
        String open() {
            'open'
        }

        PlainView payload() {
            new PlainView()
        }

        PlainView touch() {
            new PlainView()
        }
    }

    @Introspected
    static class PlainView {
        LeafView item = new LeafView()
    }

    @Introspected
    static class LeafView {
        String name = 'leaf'
        String blocked = 'leaf'
    }
}
