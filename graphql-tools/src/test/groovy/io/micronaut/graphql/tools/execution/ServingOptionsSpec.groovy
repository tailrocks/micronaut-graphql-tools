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

import graphql.ExecutionResult
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.core.convert.value.ConvertibleValues
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.internal.execution.LibraryGraphQLInvocation
import io.micronaut.graphql.tools.internal.protection.DocumentCache
import io.micronaut.http.HttpRequest
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import reactor.core.publisher.Mono

import java.util.concurrent.CompletableFuture

/** The opt-in settings about how requests are served. */
class ServingOptionsSpec extends AbstractSpec {

    static final String SPEC = 'ServingOptionsSpec'

    static final List<String> CALLS = Collections.synchronizedList([])

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  hello: String
}

type Mutation {
  write: String
}
"""

    void setup() {
        CALLS.clear()
    }

    private ExecutionResult overWebSocket(String query) {
        def library = applicationContext.getBean(GraphQLInvocation) as LibraryGraphQLInvocation
        Mono.from(library.execute(new GraphQLInvocationData(query, null, [:]), GraphQLTransport.WEBSOCKET,
                HttpRequest.GET('/graphql'), null, ConvertibleValues.empty())).block(INVOKE_TIMEOUT)
    }

    void "subscriptions-only = #only refuses a query and a mutation of a WebSocket before a resolver, and nothing over HTTP"() {
        given:
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.graphql-ws.subscriptions-only': only])

        when:
        def query = overWebSocket('{ hello }')
        def mutation = overWebSocket('mutation { write }')

        then:
        (query.errors*.message + mutation.errors*.message) == (only ? ['Only subscriptions are served over WebSocket.'] * 2 : [])
        CALLS == (only ? [] : ['hello', 'write'])

        and:
        invoke('{ hello }').errors.isEmpty()

        where:
        only << [true, false, 'yes']
    }

    void "check-idle-timeout = #check with an idle timeout of #idle and an execution timeout of 30s: starts is #starts"() {
        when:
        boolean started = true
        try {
            startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.http.check-idle-timeout': check,
                                        'micronaut.graphql.tools.execution.timeout'      : '30s',
                                        'micronaut.server.idle-timeout'                  : idle])
        } catch (BeanInstantiationException e) {
            assert e.message.contains('micronaut.server.idle-timeout')
            started = false
        }

        then:
        started == starts

        where:
        check | idle  | starts
        true  | '30s' | false
        true  | '31s' | true
        false | '30s' | true
        'yes' | '30s' | false
    }

    void "the document cache keeps at most document-cache-max-characters characters of text"() {
        given:
        def cache = new DocumentCache(size, characters)

        when:
        queries.each { query ->
            cache.getDocumentAsync(graphql.ExecutionInput.newExecutionInput(query).build(), {
                new graphql.execution.preparsed.PreparsedDocumentEntry(new graphql.language.Document([]))
            }).join()
        }

        then:
        cache.size() == kept

        where:
        size | characters | queries                                   | kept
        10   | 100        | ['a' * 40, 'b' * 40, 'c' * 40]            | 2
        10   | 100        | ['a' * 40, 'b' * 101]                     | 1
        10   | 0          | ['a' * 40, 'b' * 101]                     | 2
        2    | 1000       | ['a' * 4, 'b' * 4, 'c' * 4]               | 2
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        String hello() {
            CALLS << 'hello'
            'hello'
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Mutation {
        String write() {
            CALLS << 'write'
            'written'
        }
    }
}
