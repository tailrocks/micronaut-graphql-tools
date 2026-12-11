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
package example.library

import graphql.ExecutionResult
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.internal.model.GraphQLBeanIntrospectionRegistry
import example.typenamesuffix.model.CaptionDto
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import spock.lang.Specification

import java.util.concurrent.TimeUnit

// The application starts in strict mode (the default) over contracts and models that the code generator wrote as Groovy,
// with no hand-written dictionary, introspection or marker code.
class GeneratedBindingSpec extends Specification {

    ApplicationContext context
    GraphQL graphQL

    def setup() {
        context = ApplicationContext.run()
        graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema)).build()
    }

    def cleanup() {
        context.close()
    }

    private Map<String, Object> data(String query) {
        ExecutionResult result = graphQL.execute(query)
        assert result.errors.isEmpty(): result.errors.toString()
        result.getData()
    }

    def 'the application runs in strict mode'() {
        expect:
        context.getProperty('micronaut.graphql.tools.strict', String).orElse('true') == 'true'
    }

    def 'a query over a generated record returns its data'() {
        expect:
        data('{ book(id: "b1") { id title subtitle genre year author { name born } } }') ==
                [book: [id: 'b1', title: 'Engines', subtitle: 'A history', genre: 'HISTORY', year: 1843,
                        author: [name: 'Ada', born: '1815-12-10T00:00:00Z']]]
    }

    def 'a type contract serves a field that is absent from the record'() {
        expect:
        data('{ book(id: "b2") { summary } }') == [book: [summary: 'Cosmos (1980) by Carl']]
    }

    def 'a type contract serves a field with arguments'() {
        expect:
        data('{ book(id: "b1") { reviews(first: 1) { id stars text } } }') == [book: [reviews: [[id: 'r1', stars: 5, text: 'Superb']]]]
        ((data('{ book(id: "b1") { reviews { id } } }').book as Map).reviews as List).size() == 3
    }

    def 'a field named like a keyword binds through the coordinate of its contract'() {
        expect:
        data('{ class }') == [class: 'keyword']
    }

    def 'a custom scalar and an enum bind'() {
        expect:
        data('{ started }') == [started: '2024-01-02T03:04:05Z']
        data('{ books(filter: { genre: SCIENCE }) { title } }') == [books: [[title: 'Cosmos']]]
    }

    def 'an input that tracks omission tells omitted from null'() {
        expect:
        data('mutation { patchBook(id: "b1", patch: { title: "Engines II" }) { title subtitle year } }') ==
                [patchBook: [title: 'Engines II', subtitle: 'A history', year: 1843]]

        when:
        def cleared = data('mutation { patchBook(id: "b1", patch: { subtitle: null, year: 1850 }) { title subtitle year } }')

        then:
        cleared.patchBook == [title: 'Engines II', subtitle: null, year: 1850]
    }

    def 'a mutation over a generated input and a subscription over a generated record'() {
        given:
        ExecutionResult subscription = graphQL.execute('subscription { bookAdded { title } }')
        assert subscription.errors.isEmpty(): subscription.errors.toString()
        Publisher<ExecutionResult> events = subscription.getData()
        def received = Flux.from(events).take(1).collectList().toFuture()

        when:
        def added = data('mutation { addBook(input: { title: "Orbits", genre: SCIENCE, authorId: "a2", year: 2001 }) { title genre author { name } } }')

        then:
        added == [addBook: [title: 'Orbits', genre: 'SCIENCE', author: [name: 'Carl']]]
        received.orTimeout(10, TimeUnit.SECONDS).join()[0].getData() == [bookAdded: [title: 'Orbits']]
    }

    def 'a generated interface type is served by a hand-written class'() {
        expect:
        data('{ notes { id text } }') == [notes: [[id: 'n1', text: 'first'], [id: 'n2', text: 'second']]]
    }

    def 'an interface chain that repeats an inherited property is served by a hand-written class'() {
        expect:
        data('{ entries { id title pages } }') == [entries: [[id: 'e1', title: 'Dune', pages: 412], [id: 'e2', title: 'Emma', pages: 474]]]
    }

    def 'a generated sealed interface resolves every member'() {
        expect:
        (data('{ node(id: "b1") { __typename } }').node as Map).__typename == 'Book'
        (data('{ node(id: "a1") { __typename } }').node as Map).__typename == 'Author'
        (data('{ node(id: "r1") { __typename } }').node as Map).__typename == 'Review'
    }

    def 'a generated sealed union resolves every member'() {
        when:
        def search = data('{ search(text: "") { __typename ... on Book { title } ... on Author { name } } }')

        then:
        (search.search as List).collect { (it as Map).__typename }.unique().sort() == ['Author', 'Book']
    }

    def 'a type that belongs to two unions resolves in both'() {
        expect:
        data('{ search(text: "Engines") { __typename ... on Book { title } } }').search == [[__typename: 'Book', title: 'Engines']]
        (data('{ citations { __typename ... on Book { title } ... on Review { stars } } }').citations as List)
                .collect { (it as Map).__typename }.unique().sort() == ['Book', 'Review']
    }

    def 'a boolean field whose name starts with is binds under its schema name'() {
        expect:
        data('{ shelf(id: "s1") { id isOpen label } }') == [shelf: [id: 's1', isOpen: true, label: 'Atlas']]
    }

    def 'an open interface of a type with a type-name suffix uses its schema name'() {
        given:
        def generated = CaptionDto
        def candidate = new GraphQLBeanIntrospectionRegistry().contractCandidates.find { it.className() == generated.name }

        expect:
        generated.getAnnotation(GraphQLType).name() == 'Caption'
        candidate.simpleName() == 'CaptionDto'
        candidate.declaredName() == 'Caption'
    }
}
