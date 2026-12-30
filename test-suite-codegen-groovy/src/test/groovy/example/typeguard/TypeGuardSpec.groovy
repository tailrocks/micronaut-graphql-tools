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
package example.typeguard

import example.typeguard.model.Fielded
import example.typeguard.model.Typed
import graphql.ExecutionInput
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.core.beans.BeanIntrospection
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.security.GraphQLSecurity
import io.micronaut.security.annotation.Secured
import io.micronaut.security.authentication.Authentication
import jakarta.inject.Singleton
import spock.lang.Shared
import spock.lang.Specification

// A guard directive on an object type annotates the generated class only (#1218), and the rule on the class guards every field of the type, over
// the Groovy models of this suite.
class TypeGuardSpec extends Specification {

    @Shared ApplicationContext context
    @Shared GraphQL graphQL

    def setupSpec() {
        context = ApplicationContext.run([
                'type-guard.probe'                            : 'true',
                'micronaut.graphql.tools.schema.locations'    : 'classpath:graphql/schema.graphqls,classpath:generator/types.graphqls,classpath:query/query.graphqls',
                'micronaut.graphql.tools.strict'              : 'false',
                'micronaut.graphql.tools.manifest.enabled'    : 'false',
                'micronaut.graphql.tools.allow.inert-directives': 'open,admin'])
        graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema)).build()
    }

    def cleanupSpec() {
        context.close()
    }

    def 'the generated class carries the guard and no field of it does'() {
        given:
        def introspection = BeanIntrospection.getIntrospection(Typed)

        expect:
        introspection.annotationMetadata.stringValues(Secured) as List == ['ADMIN']
        introspection.beanProperties.size() == 2
        introspection.beanProperties.every { it.annotationMetadata.stringValues(Secured).length == 0 }
    }

    def 'an anonymous request for a field of the guarded type is denied'() {
        when:
        def result = graphQL.execute(ExecutionInput.newExecutionInput('{ typed { id secret } }').build())

        then:
        result.errors*.extensions*.code == ['UNAUTHENTICATED', 'UNAUTHENTICATED']
    }

    def 'a caller with the role reads the fields of the guarded type'() {
        when:
        def result = graphQL.execute(ExecutionInput.newExecutionInput('{ typed { id secret } }')
                .graphQLContext([(GraphQLSecurity.AUTHENTICATION_KEY): Authentication.build('root', ['ADMIN'])])
                .build())

        then:
        result.errors.isEmpty()
        result.getData() == [typed: [id: '1', secret: 'hidden']]
    }

    def 'an anonymous request for a guarded field is still denied'() {
        when:
        def result = graphQL.execute(ExecutionInput.newExecutionInput('{ fielded { id secret } }').build())

        then:
        result.errors.size() == 1
        result.errors[0].extensions.code == 'UNAUTHENTICATED'
    }

    @Singleton
    @Requires(property = 'type-guard.probe', value = 'true')
    @GraphQLRootResolver
    static class Probe {
        Typed typed() {
            new Typed('1', 'hidden')
        }

        Fielded fielded() {
            new Fielded('1', 'hidden')
        }
    }
}
