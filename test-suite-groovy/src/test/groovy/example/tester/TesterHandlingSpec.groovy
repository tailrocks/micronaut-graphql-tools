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
package example.tester

import io.micronaut.graphql.tools.testing.GraphQLTester
import jakarta.inject.Inject
import spock.lang.Specification

abstract class TesterHandlingSpec extends Specification {

    @Inject
    GraphQLTester tester

    // tag::data[]
    void 'a query returns its data'() {
        when:
        def response = tester.execute('{ testerBook(id: "b1") { id title } }')

        then:
        response.assertNoErrors()
                .assertPath('testerBook.title', 'Book b1')
                .assertPath('testerBook', [id: 'b1', title: 'Book b1'])
        response.path('testerBook.id', String).get() == 'b1'
    }
    // end::data[]
    // tag::variables[]
    void 'variables and the operation name are sent'() {
        expect:
        tester.request('query Pages($count: Int!) { testerPages(count: $count) } query Other { testerPages(count: 1) }')
                .operationName('Pages')
                .variable('count', 21)
                .execute()
                .assertNoErrors()
                .assertPath('testerPages', 42)
    }
    // end::variables[]
    // tag::errors[]
    void 'an exception of a resolver is an error of its field'() {
        when:
        def response = tester.execute('{ testerFailing }')

        then:
        response.assertErrorCount(1).assertErrorPath('testerFailing').assertErrorExtension('code', 'INTERNAL_ERROR')
        response.assertPathNull('testerFailing')
        response.errors.size() == 1
    }
    // end::errors[]
    // tag::context[]
    void 'a context value reaches the resolver'() {
        expect:
        tester.request('{ testerWhoAmI }').context('tester.user', 'alice').execute()
                .assertNoErrors()
                .assertPath('testerWhoAmI', 'alice')
    }
    // end::context[]
    // tag::extensions[]
    void 'extensions reach the contributor'() {
        expect:
        tester.request('{ testerQueryHash }')
                .extension('persistedQuery', [version: 1, sha256Hash: 'abc123'])
                .execute()
                .assertNoErrors()
                .assertPath('testerQueryHash', 'abc123')
    }
    // end::extensions[]

}
