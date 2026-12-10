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
package io.micronaut.graphql.tools.codegen.schema

import io.micronaut.graphql.tools.codegen.ClientStyle
import io.micronaut.graphql.tools.codegen.Diagnostic
import io.micronaut.graphql.tools.codegen.Mode
import io.micronaut.graphql.tools.codegen.Options
import spock.lang.Specification
import spock.lang.Unroll

/**
 * One operation name, one operation: client mode rejects two operations with one name whatever their roots, query, mutation or
 * subscription, in both client styles. This pins the rule of the GraphQL specification (Operation Name Uniqueness) as the code
 * states it today, so a change to the rule fails here first.
 */
class OperationNameUniquenessSpec extends Specification {

    static final String SCHEMA = '''
        type Query { books: [Book!]! }
        type Mutation { rename(id: ID!): Book }
        type Subscription { changed: Book }
        type Book { id: ID! }
    '''

    static final String QUERY = 'query Shared { books { id } }'
    static final String MUTATION = 'mutation Shared { rename(id: "1") { id } }'
    static final String SUBSCRIPTION = 'subscription Shared { changed { id } }'

    static IrResult build(ClientStyle style, SchemaSource first, SchemaSource second) {
        def options = Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(style).build()
        IrBuilder.fromSources([new SchemaSource('schema.graphqls', SCHEMA)], options, [],
                OperationInput.sources([first, second]))
    }

    @Unroll
    def "a query, a mutation and a subscription with one name are one duplicate-operation error that names both files, in #style"() {
        given:
        def pairs = [
                [new SchemaSource('query.graphql', QUERY), new SchemaSource('mutation.graphql', MUTATION)],
                [new SchemaSource('query.graphql', QUERY), new SchemaSource('subscription.graphql', SUBSCRIPTION)],
                [new SchemaSource('mutation.graphql', MUTATION), new SchemaSource('subscription.graphql', SUBSCRIPTION)],
        ]

        when:
        def results = pairs.collect { build(style, it[0], it[1]) }

        then:
        results.every { it.hasErrors() && it.ir().operations().empty }
        results.every { it.diagnostics()*.code() == [Diagnostic.DUPLICATE_OPERATION] }
        [pairs, results].transpose().every { pair, result ->
            def message = result.diagnostics()[0].message()
            message.contains("'Shared' is defined twice") && message.contains(pair[0].relativePath()) && message.contains(pair[1].relativePath())
        }

        where:
        style << [ClientStyle.DEFAULT, ClientStyle.APOLLO_LEGACY]
    }

    @Unroll
    def "a query and a mutation with different names build without a diagnostic, in #style"() {
        given:
        def other = MUTATION.replace('Shared', 'Renamed')

        expect:
        build(style, new SchemaSource('query.graphql', QUERY), new SchemaSource('mutation.graphql', other)).diagnostics().empty

        where:
        style << [ClientStyle.DEFAULT, ClientStyle.APOLLO_LEGACY]
    }
}
