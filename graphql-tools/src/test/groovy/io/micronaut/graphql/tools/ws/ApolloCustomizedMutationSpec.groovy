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
package io.micronaut.graphql.tools.ws

import graphql.ExecutionInput
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLJsonSerializer
import io.micronaut.configuration.graphql.ws.GraphQLWsConfiguration
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsConfiguration
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsResponse
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.json.JsonMapper
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.scheduling.executor.ExecutorSelector
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsHandler
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.websocket.CloseReason
import io.micronaut.websocket.WebSocketSession
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono

/**
 * A mutation does not run over the Apollo protocol, whatever a {@code GraphQLExecutionInputCustomizer} makes of the query after the
 * client sent it: the refusal looks at the {@code ExecutionInput} that is executed.
 */
class ApolloCustomizedMutationSpec extends AbstractSpec {

    static final String SPEC_NAME = 'ApolloCustomizedMutationSpec'
    static final List<String> RAN = Collections.synchronizedList([])

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  mutation: Mutation
}

type Query {
  hello: String
}

type Mutation {
  save: String
}
"""

    void setup() {
        RAN.clear()
    }

    def "a query that a customizer rewrites into a mutation is not executed over Apollo, and the client is told"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.executor': 'none'])
        List<Map> sent = []
        List<CloseReason> closed = []
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String text, Argument type -> new JsonSlurper().parseText(text) }
        GraphQLJsonSerializer serializer = Mock(GraphQLJsonSerializer)
        serializer.serialize(_) >> { args ->
            GraphQLApolloWsResponse response = args[0]
            Map message = [type: response.type]
            if (response.id != null) {
                message.id = response.id
            }
            if (response.payload != null) {
                message.payload = response.payload.specification
            }
            JsonOutput.toJson(message)
        }
        def handler = new LibraryGraphQLApolloWsHandler(applicationContext.getBean(GraphQLInvocation), json, serializer,
                new GraphQLApolloWsConfiguration(), new GraphQLWsConfiguration(), Mock(TaskScheduler), [], applicationContext.getBean(GraphQLToolsConfiguration),
                applicationContext.getBean(ExecutorSelector), applicationContext)
        def attributes = [:]
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { CharSequence key, Object value -> attributes[key.toString()] = value; null }
        session.get(_, _) >> { CharSequence key, Class type -> Optional.ofNullable(attributes[key.toString()]) }
        session.remove(_) >> { CharSequence key -> attributes.remove(key.toString()); null }
        session.send(_) >> { args -> sent << (new JsonSlurper().parseText(args[0].toString()) as Map); Mono.empty() }
        session.close(_) >> { CloseReason reason -> closed << reason; null }
        handler.onOpen(session, Mock(HttpRequest))

        expect: 'the rewrite does produce a mutation that runs when nothing refuses it'
        invoke('{ hello }').data == [save: 'saved']
        RAN == ['save']

        when:
        RAN.clear()
        handler.onMessage('{"type":"connection_init"}', session)
        sent.clear()
        handler.onMessage('{"id":"5","type":"start","payload":{"query":"{ hello }"}}', session)

        then:
        RAN.isEmpty()
        sent*.type == ['error']
        sent*.id == ['5']
        sent[0].payload.errors*.message == ['A mutation cannot be executed over the Apollo protocol. Send it with POST.']
        sent[0].payload.errors*.extensions == [[code: 'METHOD_NOT_ALLOWED']]
        closed.isEmpty()

        when: 'the id is free again, and a query that nothing rewrites runs'
        sent.clear()
        handler.onMessage('{"id":"5","type":"start","payload":{"query":"query Keep { hello }","operationName":"Keep"}}', session)

        then:
        RAN == ['hello']
        sent*.type == ['data', 'complete']
        sent[0].payload == [data: [hello: 'world']]
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Resolver {
        String hello() {
            RAN << 'hello'
            'world'
        }

        String save() {
            RAN << 'save'
            'saved'
        }
    }

    /** Rewrites {@code { hello }} into a mutation, unless the operation is named {@code Keep}. */
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class RewritingCustomizer implements GraphQLExecutionInputCustomizer {
        @Override
        Publisher<ExecutionInput> customize(ExecutionInput executionInput, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            if (executionInput.operationName == 'Keep') {
                return Mono.just(executionInput)
            }
            Mono.just(ExecutionInput.newExecutionInput().query('mutation { save }').build())
        }
    }
}
