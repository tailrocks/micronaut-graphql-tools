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
package io.micronaut.graphql.tools.wiring

import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import jakarta.inject.Singleton
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux

/** A field of an object type whose type is a root operation type. */
class RootTypeFieldSpec extends AbstractSpec {

    static final String SPEC_NAME = 'RootTypeFieldSpec'
    static final String RELAY = 'RootTypeFieldSpec.relay'
    static final String UNION = 'RootTypeFieldSpec.union'

    static final String SCHEMA = """
type Query { ping: String payload: Payload }
type Mutation { touch: Payload }
type Payload { query: Query }
"""

    void "the root fields keep working beside a field that returns the query type, whose fields the root resolvers serve: #query"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        def result = executeQuery(query)

        then:
        result.errors.isEmpty()
        result.data == data

        where:
        query                                                   | data
        '{ ping }'                                              | [ping: 'pong']
        '{ payload { query { ping } } }'                        | [payload: [query: [ping: 'pong']]]
        '{ payload { query { ping __typename } } }'             | [payload: [query: [ping: 'pong', __typename: 'Query']]]
        '{ payload { query { payload { query { ping } } } } }'  | [payload: [query: [payload: [query: [ping: 'pong']]]]]
        'mutation { touch { query { ping } } }'                 | [touch: [query: [ping: 'pong']]]
    }

    void "the value of a field of the query type can be of any class, and of another one for each field"() {
        given:
        startContext("""
type Query { ping: String payload: Payload other: Other }
type Mutation { touch: Payload }
type Payload { query: Query }
type Other { query: Query! }
""", SPEC_NAME, ['spec.other': true])

        when:
        def result = executeQuery('{ payload { query { ping } } other { query { ping } } }')

        then:
        result.errors.isEmpty()
        result.data == [payload: [query: [ping: 'pong']], other: [query: [ping: 'pong']]]
    }

    void "a field that returns the #operation type fails the startup"() {
        when:
        startContext("""
type Query { ping: String payload: Payload }
type Mutation { touch: Payload }
type Subscription { ticks: String }
type Payload { query: Query ${operation}: ${type} }
""", SPEC_NAME, ['spec.subscription': true])
        getGraphQLBean()

        then:
        Exception e = thrown()
        e.message.contains('[unsupported-return-type]')
        e.message.contains("Payload.${operation}")
        e.message.contains("the ${operation} type")

        where:
        operation      | type
        'mutation'     | 'Mutation'
        'subscription' | 'Subscription'
    }

    void "the query type that implements an interface resolves through it beside a field of the query type: #fields"() {
        given:
        startContext("""
type Query implements Node { id: ID! ${fields} }
interface Node { id: ID! }
type RelayItem implements Node { id: ID! }
""", RELAY, ['spec.node': true])

        when:
        def result = executeQuery('{ node { id __typename } relay { node { id __typename } } }')

        then:
        result.errors.isEmpty()
        result.data == [node: [id: 'root', __typename: 'Query'], relay: [node: [id: 'root', __typename: 'Query']]]

        where:
        fields << ['relay: Query! node: Node', 'node: Node relay: Query!']
    }

    void "the query type that is a member of a union resolves through it: #members"() {
        given:
        startContext("""
type Query { ping: String any(root: Boolean!): Any }
union Any = ${members}
type Item { id: ID! }
""", UNION)

        when:
        def result = executeQuery('{ query: any(root: true) { __typename ... on Query { ping } } '
                + 'item: any(root: false) { __typename ... on Item { id } } }')

        then:
        result.errors.isEmpty()
        result.data == [query: [__typename: 'Query', ping: 'pong'], item: [__typename: 'Item', id: 'item']]

        where:
        members << ['Query | Item', 'Item | Query']
    }

    void "a field whose interface or union holds the mutation type fails the startup: #abstractType"() {
        when:
        startContext("""
type Query { id: ID! relay: Query! node: Node }
type Mutation ${implementation} { id: ID! }
${abstractType}
type RelayItem ${implementation} { id: ID! }
""", RELAY, ['spec.node': true, 'spec.mutation': true])
        getGraphQLBean()

        then:
        Exception e = thrown()
        e.message.contains('[unsupported-return-type]')

        where:
        abstractType                        | implementation
        'interface Node { id: ID! }'        | 'implements Node'
        'union Node = Mutation | RelayItem' | ''
    }

    @Factory
    @Requires(property = 'spec.name', value = RELAY)
    @Requires(property = 'spec.mutation')
    static class MutationDictionary {
        @Bean
        @Singleton
        GraphQLSchemaMappingDictionaryCustomizer mutationMember() {
            return { dictionary -> dictionary.registerType('Mutation', MutationNode) }
        }
    }

    /** The class of the mutation type as an implementation of the interface and a member of the union. */
    static class MutationNode implements Node {
    }

    @Singleton
    @Requires(property = 'spec.name', value = UNION)
    @GraphQLRootResolver
    static class UnionRoot {
        String ping() {
            'pong'
        }

        Any any(boolean root) {
            root ? new QueryMember() : new UnionItem()
        }
    }

    @Factory
    @Requires(property = 'spec.name', value = UNION)
    static class UnionDictionary {
        @Bean
        @Singleton
        GraphQLSchemaMappingDictionaryCustomizer queryMember() {
            return { dictionary -> dictionary.registerType('Query', QueryMember) }
        }
    }

    static interface Any {
    }

    /** The class of the query type as a member of the union: the dictionary names it. */
    static class QueryMember implements Any {
    }

    @GraphQLType(name = 'Item')
    static class UnionItem implements Any {
        String id = 'item'
    }

    @Singleton
    @Requires(property = 'spec.name', value = RELAY)
    @GraphQLRootResolver
    static class RelayRoot {
        String id() {
            'root'
        }

        RelayValue relay() {
            new RelayValue()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = RELAY)
    @Requires(property = 'spec.node')
    @GraphQLRootResolver
    static class RelayNode {
        Node node() {
            new QueryNode()
        }
    }

    /** What a field of the query type returns: nothing is read from it. */
    static class RelayValue {
    }

    static interface Node {
    }

    /** The class of the query type as an implementation of the interface. */
    @GraphQLType(name = 'Query')
    static class QueryNode implements Node {
    }

    @GraphQLType(name = 'RelayItem')
    static class RelayItem implements Node {
        String id = 'item'
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        String ping() {
            'pong'
        }

        Payload payload() {
            new Payload()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.other')
    @GraphQLRootResolver
    static class OtherQuery {
        Other other() {
            new Other()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Mutation {
        Payload touch() {
            new Payload()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.subscription')
    @GraphQLRootResolver
    static class Subscription {
        Publisher<String> ticks() {
            Flux.just('tick')
        }
    }

    /** Stands for the query type. It has the members of the type, so only the choice of the binding keeps them unused. */
    @GraphQLType
    static class Marker {
        String ping = 'not the root resolver'
        Payload payload
    }

    @GraphQLType
    static class MutationMarker {
        Payload touch
    }

    @GraphQLType
    static class SubscriptionMarker {
        String ticks = 'not the root resolver'
    }

    @GraphQLType
    static class Payload {
        Marker query = new Marker()
        MutationMarker mutation = new MutationMarker()
        SubscriptionMarker subscription = new SubscriptionMarker()
    }

    @GraphQLType
    static class Other {
        Object query = new Object()
    }
}
