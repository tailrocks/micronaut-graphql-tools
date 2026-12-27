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
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.security.authentication.Authentication
import jakarta.inject.Singleton
import spock.lang.Specification

import java.util.stream.Stream

/** The guard of a record accessor on a field that the record binds under another name. */
class RecordAccessorGuardSpec extends Specification {

    private static ExecutionResult run(ApplicationContext context, String field, String role) {
        context.getBean(GraphQL).execute(ExecutionInput.newExecutionInput()
                .query("{ value { ${field} } }")
                .graphQLContext([(GraphQLSecurity.AUTHENTICATION_KEY): Authentication.build('user', [role])])
                .build())
    }

    void "the guard of the accessor applies to the field: #type"() {
        given:
        TypeDefinitionRegistry registry = new SchemaParser().parse("""
schema { query: Query }
type Query { value: ${type} }
type ${type} { ${field}: String }
""")
        def context = ApplicationContext.builder(['spec.name': "RecordAccessorGuardSpec.${type}".toString()], 'test')
                .singletons(registry)
                .start()

        when:
        def allowed = run(context, field, 'ROLE_X')
        def denied = run(context, field, 'ROLE_Y')

        then:
        allowed.errors.isEmpty()
        allowed.getData() == [value: [(field): 'raw']]
        denied.errors*.extensions.code == ['FORBIDDEN']
        denied.getData() == [value: [(field): null]]

        cleanup:
        context?.close()

        where:
        type                         | field
        'RenamedByGetterRecord'      | 'other'
        'GuardedAccessorRecord'      | 'case'
        'GuardedBothRecord'          | 'case'
        'GuardedPlainAccessorRecord' | 'case'
        'GuardedComponentRecord'     | 'case'
    }

    void "a rule on a getter that names the field but is not read fails the start"() {
        given:
        TypeDefinitionRegistry registry = new SchemaParser().parse("""
schema { query: Query }
type Query { value: ${type} }
type ${type} { ${field}: String }
""")

        when:
        def context = ApplicationContext.builder(['spec.name': "RecordAccessorGuardSpec.${type}".toString()], 'test')
                .singletons(registry)
                .start()

        then:
        def failure = thrown(Exception)
        def messages = Stream.iterate((Throwable) failure, { it != null }, { it.cause })*.message.join('\n')
        messages.contains("The method getRaw() of ${getClass().packageName}.${type} names the field ${type}.${field}")

        cleanup:
        context?.close()

        where:
        type                         | field
        'RuleOnRenamingGetterRecord' | 'other'
        'RuleOnNamedGetterRecord'    | 'raw'
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorGuardSpec.RuleOnRenamingGetterRecord')
    @GraphQLRootResolver
    static class RuleOnRenamingGetterRecordQuery {
        RuleOnRenamingGetterRecord value() {
            new RuleOnRenamingGetterRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorGuardSpec.RuleOnNamedGetterRecord')
    @GraphQLRootResolver
    static class RuleOnNamedGetterRecordQuery {
        RuleOnNamedGetterRecord value() {
            new RuleOnNamedGetterRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorGuardSpec.RenamedByGetterRecord')
    @GraphQLRootResolver
    static class RenamedByGetterRecordQuery {
        RenamedByGetterRecord value() {
            new RenamedByGetterRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorGuardSpec.GuardedAccessorRecord')
    @GraphQLRootResolver
    static class GuardedAccessorRecordQuery {
        GuardedAccessorRecord value() {
            new GuardedAccessorRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorGuardSpec.GuardedBothRecord')
    @GraphQLRootResolver
    static class GuardedBothRecordQuery {
        GuardedBothRecord value() {
            new GuardedBothRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorGuardSpec.GuardedPlainAccessorRecord')
    @GraphQLRootResolver
    static class GuardedPlainAccessorRecordQuery {
        GuardedPlainAccessorRecord value() {
            new GuardedPlainAccessorRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorGuardSpec.GuardedComponentRecord')
    @GraphQLRootResolver
    static class GuardedComponentRecordQuery {
        GuardedComponentRecord value() {
            new GuardedComponentRecord('raw')
        }
    }
}
