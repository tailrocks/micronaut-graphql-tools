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
import io.micronaut.graphql.tools.codegen.DuplicateOperations
import io.micronaut.graphql.tools.codegen.GraphQLCodeGenerator
import io.micronaut.graphql.tools.codegen.Mode
import io.micronaut.graphql.tools.codegen.Options
import io.micronaut.graphql.tools.codegen.OperationPackages
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * One operation name, one operation: client mode rejects two operations with one name, whatever their roots, query, mutation or
 * subscription, in both client styles. The GraphQL specification requires the names to be unique within one document (Operation
 * Name Uniqueness); across documents this generator applies the same rule to the whole operation set. A change to the rule fails here first.
 */
class OperationNameUniquenessSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''
        type Query { books: [Book!]! }
        type Mutation { rename(id: ID!): Book }
        type Subscription { changed: Book }
        type Book { id: ID! }
    '''

    static final String QUERY = 'query Shared { books { id } }'
    static final String MUTATION = 'mutation Shared { rename(id: "1") { id } }'
    static final String SUBSCRIPTION = 'subscription Shared { changed { id } }'

    static IrResult build(ClientStyle style, SchemaSource first, SchemaSource second,
                          DuplicateOperations duplicates = DuplicateOperations.ERROR) {
        def options = Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(style)
                .duplicateOperations(duplicates).build()
        IrBuilder.fromSources([new SchemaSource('schema.graphqls', SCHEMA)], options, [],
                OperationInput.sources([first, second]))
    }

    static List<List<SchemaSource>> crossKindPairs() {
        [
                [new SchemaSource('query.graphql', QUERY), new SchemaSource('mutation.graphql', MUTATION)],
                [new SchemaSource('query.graphql', QUERY), new SchemaSource('subscription.graphql', SUBSCRIPTION)],
                [new SchemaSource('mutation.graphql', MUTATION), new SchemaSource('subscription.graphql', SUBSCRIPTION)],
        ]
    }

    @Unroll
    def "a query, a mutation and a subscription with one name are one duplicate-operation error that names both files, in #style"() {
        given:
        def pairs = crossKindPairs()

        when:
        def results = pairs.collect { build(style, it[0], it[1]) }

        then:
        results.every { it.hasErrors() && it.ir().operations().empty }
        results.every { it.diagnostics()*.code() == [Diagnostic.DUPLICATE_OPERATION] }
        [pairs, results].transpose().every { pair, result ->
            def message = result.diagnostics()[0].message()
            message.contains("'Shared' is defined twice") && message.contains(pair[0].path()) && message.contains(pair[1].path())
        }

        where:
        style << [ClientStyle.DEFAULT, ClientStyle.APOLLO_LEGACY]
    }

    @Unroll
    def "DEDUPLICATE does not relax the cross-kind case: a query, a mutation and a subscription with one name stay an error, in #style"() {
        given:
        def pairs = crossKindPairs()

        when:
        def results = pairs.collect { build(style, it[0], it[1], DuplicateOperations.DEDUPLICATE) }

        then:
        results.every { it.hasErrors() && it.ir().operations().empty }
        results.every { it.diagnostics()*.code() == [Diagnostic.DUPLICATE_OPERATION] }

        where:
        style << [ClientStyle.DEFAULT, ClientStyle.APOLLO_LEGACY]
    }

    @Unroll
    def "a duplicate operation name makes client generation emit no file, and one duplicate-operation error names both files, in #style"() {
        given:
        def work = Files.createTempDirectory(dir, 'operation-names')
        Files.createDirectories(work.resolve('schema'))
        Files.createDirectories(work.resolve('ops'))
        Files.writeString(work.resolve('schema/schema.graphqls'), SCHEMA)
        Files.writeString(work.resolve('ops/query.graphql'), QUERY)
        Files.writeString(work.resolve('ops/mutation.graphql'), MUTATION)
        def options = Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(style).build()

        when:
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options)
                .withSchemaDirectory(work.resolve('schema')).withOperationDirectory(work.resolve('ops')).build().generate()
        def errors = result.diagnostics().findAll { it.isError() }

        then:
        result.files().empty
        errors*.code() == [Diagnostic.DUPLICATE_OPERATION]
        errors[0].message().contains("'Shared' is defined twice") && errors[0].message().contains('query.graphql')
                && errors[0].message().contains('mutation.graphql')

        where:
        style << [ClientStyle.DEFAULT, ClientStyle.APOLLO_LEGACY]
    }

    def "the path of a document names it in a diagnostic, and operationPackages SOURCE takes the package from its relativePath"() {
        given:
        def nested = new SchemaSource('ops/users/find.graphql', 'query Find { books { id } }', 'users/find.graphql')
        def options = Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY)
                .operationPackages(OperationPackages.SOURCE).build()

        when:
        def result = IrBuilder.fromSources([new SchemaSource('schema.graphqls', SCHEMA)], options, [], OperationInput.sources([nested]))
        def clash = build(ClientStyle.DEFAULT, nested, new SchemaSource('ops/mutation/mutation.graphql', 'mutation Find { rename(id: "1") { id } }',
                'mutation/mutation.graphql'))

        then:
        nested.path() != nested.relativePath()
        result.ir().operations()*.origin()*.path() == ['ops/users/find.graphql']
        result.ir().operations()*.names()*.packageName() == ['com.example.model.users']
        clash.diagnostics()[0].message().contains('ops/users/find.graphql')
        clash.diagnostics()[0].message().contains('ops/mutation/mutation.graphql')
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
