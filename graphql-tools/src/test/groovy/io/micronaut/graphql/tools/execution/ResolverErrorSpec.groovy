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
package io.micronaut.graphql.tools.execution

import graphql.GraphQLError
import graphql.GraphqlErrorException
import graphql.execution.ResultPath
import graphql.language.SourceLocation
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language

import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

class ResolverErrorSpec extends AbstractSpec {

    static final String SPEC_NAME = 'ResolverErrorSpec'

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  hello: String
  overflow: String
  assertion: String
  linkage: String
  published: String
  outOfMemory: String
  parent: Parent
  noMessage: String
  noMessageWithPath: String
  builtWithoutMessage: String
}

type Parent {
  overflow: String
  name: String
}
"""

    void setup() {
        startContext(SCHEMA, SPEC_NAME)
    }

    private Map execute(String query) {
        graphQLBean.executeAsync(graphql.ExecutionInput.newExecutionInput(query).build())
                .get(10, TimeUnit.SECONDS).toSpecification()
    }

    void "an Error of a synchronous resolver is an error of its field: #field"() {
        when:
        Map response = execute("{ hello $field }")

        then:
        response.data == [hello: 'world', (field): null]
        response.errors.size() == 1
        response.errors[0].path == [field]
        response.errors[0].message == 'Internal server error'
        response.errors[0].extensions.code == 'INTERNAL_ERROR'

        where:
        field << ['overflow', 'assertion', 'linkage', 'published']
    }

    void "an Error of a synchronous child of an asynchronous parent is an error of its field"() {
        when:
        Map response = execute('{ parent { name overflow } }')

        then:
        response.data == [parent: [name: 'parent', overflow: null]]
        response.errors*.path == [['parent', 'overflow']]
        response.errors[0].extensions.code == 'INTERNAL_ERROR'
    }

    void "an OutOfMemoryError of a synchronous resolver fails the execution"() {
        when:
        execute('{ hello outOfMemory }')

        then:
        Throwable failure = thrown()
        (failure instanceof ExecutionException ? failure.cause : failure) instanceof OutOfMemoryError
    }

    void "a GraphQLError without a message keeps its code and gets the generic message: #field"() {
        when:
        Map response = execute("{ $field }")

        then:
        response.errors.size() == 1
        response.errors[0].message == 'Internal server error'
        response.errors[0].extensions.code == 'NO_MESSAGE'
        response.errors[0].path == [field]

        where:
        field << ['noMessage', 'noMessageWithPath', 'builtWithoutMessage']
    }

    static class NoMessage extends RuntimeException implements GraphQLError {
        private final String field

        NoMessage(String field) {
            this.field = field
        }

        @Override
        String getMessage() {
            null
        }

        @Override
        List<SourceLocation> getLocations() {
            field == null ? null : [new SourceLocation(1, 3)]
        }

        @Override
        List<Object> getPath() {
            field == null ? null : [field] as List<Object>
        }

        @Override
        graphql.ErrorClassification getErrorType() {
            graphql.ErrorType.DataFetchingException
        }

        @Override
        Map<String, Object> getExtensions() {
            [code: 'NO_MESSAGE'] as Map<String, Object>
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        String hello() {
            'world'
        }

        String overflow() {
            throw new StackOverflowError()
        }

        String assertion() {
            throw new AssertionError((Object) 'broken')
        }

        String linkage() {
            throw new NoClassDefFoundError('missing')
        }

        reactor.core.publisher.Mono<String> published() {
            throw new StackOverflowError()
        }

        String outOfMemory() {
            throw new OutOfMemoryError('test')
        }

        java.util.concurrent.CompletionStage<Parent> parent() {
            java.util.concurrent.CompletableFuture.supplyAsync { new Parent() }
        }

        String noMessage() {
            throw new NoMessage(null)
        }

        String noMessageWithPath() {
            throw new NoMessage('noMessageWithPath')
        }

        String builtWithoutMessage() {
            throw GraphqlErrorException.newErrorException().extensions([code: 'NO_MESSAGE'] as Map<String, Object>).build()
        }
    }

    @io.micronaut.core.annotation.Introspected
    @GraphQLType
    static class Parent {
        String getName() {
            'parent'
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @io.micronaut.graphql.tools.annotation.GraphQLTypeResolver(Parent.class)
    static class ParentResolver {
        String overflow(Parent parent) {
            throw new StackOverflowError()
        }
    }
}
