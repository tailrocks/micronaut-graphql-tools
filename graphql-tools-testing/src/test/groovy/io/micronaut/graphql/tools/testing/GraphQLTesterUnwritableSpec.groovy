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
package io.micronaut.graphql.tools.testing

import graphql.GraphQL
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import jakarta.inject.Singleton
import spock.lang.AutoCleanup
import spock.lang.Specification

/** The tester sees the errors that a transport sends: those of a value that a field cannot write do not show it. */
class GraphQLTesterUnwritableSpec extends Specification {

    static final String SPEC = 'GraphQLTesterUnwritableSpec'

    @AutoCleanup
    ApplicationContext context = ApplicationContext.run(['spec.name': SPEC, 'micronaut.graphql.tools.eager-init': false])

    void "the error of a value that the field cannot write does not show it"() {
        when:
        def response = new GraphQLTester(context.getBean(GraphQLInvocation)).execute('{ shade }')

        then:
        response.assertErrorCount(1)
                .assertErrorMessage("Can't serialize value (/shade) : the value could not be written as the type of the field")
                .assertErrorPath('shade')
        !response.errors.toString().contains('held-back-value')
    }

    @Factory
    @Requires(property = 'spec.name', value = SPEC)
    static class Engine {

        @Singleton
        GraphQL graphQL() {
            def types = new SchemaParser().parse('type Query { shade: Shade } enum Shade { LIGHT DARK }')
            def wiring = RuntimeWiring.newRuntimeWiring()
                    .type('Query') { it.dataFetcher('shade') { 'held-back-value' } }
                    .build()
            GraphQL.newGraphQL(new SchemaGenerator().makeExecutableSchema(types, wiring)).build()
        }
    }
}
