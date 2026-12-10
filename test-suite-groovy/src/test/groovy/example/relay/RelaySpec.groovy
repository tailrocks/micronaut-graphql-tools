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
package example.relay

import graphql.ExecutionInput
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext

// The Groovy suite runs on the JVM: a Relay connection that is bound to own classes, with strict mode at its default.
class RelaySpec extends RelayPagingSpec {

    void 'a negative first and a huge first are handled'() {
        given:
        ApplicationContext context = ApplicationContext.run([:], RelayFixtures.RELAY)

        when:
        def result = GraphQL.newGraphQL(context.getBean(GraphQLSchema)).build()
                .execute(ExecutionInput.newExecutionInput().query(PAGE).variables([first: -1]).build())

        then:
        !result.errors.isEmpty()
        (page(context, Integer.MAX_VALUE, null).edges as List).size() == 5

        cleanup:
        context?.close()
    }

    void 'an overflowing cursor is rejected'() {
        given:
        ApplicationContext context = ApplicationContext.run([:], RelayFixtures.RELAY)

        when:
        def results = ['offset:2147483647', 'garbage0'].collect { String text ->
            GraphQL.newGraphQL(context.getBean(GraphQLSchema)).build()
                    .execute(ExecutionInput.newExecutionInput().query(PAGE)
                            .variables([first: 2, after: Base64.encoder.encodeToString(text.bytes)]).build())
        }

        then:
        results.every { !it.errors.isEmpty() }

        cleanup:
        context?.close()
    }

    void 'a page after the last cursor is empty'() {
        given:
        ApplicationContext context = ApplicationContext.run([:], RelayFixtures.RELAY)

        when:
        String last = (page(context, 5, null).pageInfo as Map<String, Object>).endCursor
        Map<String, Object> connection = page(context, 2, last)
        Map<String, Object> pageInfo = connection.pageInfo as Map<String, Object>

        then:
        connection.edges == []
        pageInfo.hasNextPage == false
        pageInfo.startCursor == null
        pageInfo.endCursor == null

        cleanup:
        context?.close()
    }

}
