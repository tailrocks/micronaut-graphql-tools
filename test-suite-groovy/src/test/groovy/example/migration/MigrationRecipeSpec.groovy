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
package example.migration

import graphql.ExecutionResult
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.manifest.BindingManifest
import spock.lang.Specification

abstract class MigrationRecipeSpec extends Specification {

    protected static ExecutionResult execute(Map<String, Object> properties, String environment, String query) {
        ApplicationContext context = ApplicationContext.run(properties, environment)
        try {
            return GraphQL.newGraphQL(context.getBean(GraphQLSchema)).build().execute(query)
        } finally {
            context.close()
        }
    }

    protected static String failureCode(Map<String, Object> properties, String environment) {
        try {
            execute(properties, environment, '{ __typename }')
            return null
        } catch (Exception e) {
            Throwable cause = e
            while (!(cause instanceof SchemaBindingException) && cause.cause != null && !cause.cause.is(cause)) {
                cause = cause.cause
            }
            assert cause instanceof SchemaBindingException: cause.toString()
            String message = cause.message
            return message.substring(1, message.indexOf(']'))
        }
    }

    // tag::recipe[]
    void 'the migration settings turn a failure into a finding in the manifest'() {
        given:
        Map<String, Object> settings = [
                'micronaut.graphql.tools.strict'           : false,
                'micronaut.graphql.tools.checks.unwired-directive': 'fail',
                'micronaut.graphql.tools.checks.root-method-several-operations': 'fail',
                'micronaut.graphql.tools.precedence'       : 'resolver-first',
                'micronaut.graphql.tools.manifest.enabled' : true
        ]

        expect:
        failureCode([:], MigrationFixtures.FINDINGS) == 'unreachable-type'

        when:
        ApplicationContext context = ApplicationContext.run(settings, MigrationFixtures.FINDINGS)
        List<String> lines
        try {
            context.getBean(GraphQLSchema)
            lines = context.getBean(BindingManifest).lines
        } finally {
            context.close()
        }

        then:
        lines.any { it.startsWith('!unreachable-type ') }
    }
    // end::recipe[]
}
