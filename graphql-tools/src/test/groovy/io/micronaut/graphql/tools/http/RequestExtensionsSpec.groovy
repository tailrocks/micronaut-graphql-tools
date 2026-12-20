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
package io.micronaut.graphql.tools.http

import graphql.ExecutionInput
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationCreateStateParameters
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.internal.http.LibraryGraphQLController
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.MutableHttpResponse
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import reactor.core.publisher.Mono

import java.time.Duration

/**
 * The {@code extensions} member of a GraphQL-over-HTTP request reaches {@link ExecutionInput#getExtensions()}: from the JSON
 * body of a POST, from the {@code extensions} query parameter of a GET or a POST, and a value that is not a JSON object
 * answers 400 like unparseable variables.
 */
class RequestExtensionsSpec extends AbstractSpec {

    static final String SPEC = 'RequestExtensionsSpec'

    static final List<Map<String, Object>> SEEN = Collections.synchronizedList([])

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  hello: String
}
"""

    void setup() {
        SEEN.clear()
        startContext(SCHEMA, SPEC)
    }

    private MutableHttpResponse<String> post(String body) {
        def request = HttpRequest.POST('/graphql', body).contentType(MediaType.APPLICATION_JSON_TYPE)
        Mono.from(controller().post(null, null, null, null, body, request)).block(Duration.ofSeconds(10))
    }

    private MutableHttpResponse<String> postWithParameters(String query, String extensions) {
        def request = HttpRequest.POST('/graphql', '').contentType(MediaType.TEXT_PLAIN_TYPE)
        Mono.from(controller().post(query, null, null, extensions, null, request)).block(Duration.ofSeconds(10))
    }

    private MutableHttpResponse<String> get(String query, String extensions) {
        def request = HttpRequest.GET('/graphql')
        Mono.from(controller().get(query, null, null, extensions, request)).block(Duration.ofSeconds(10))
    }

    private LibraryGraphQLController controller() {
        applicationContext.getBean(LibraryGraphQLController)
    }

    void "the extensions of a JSON POST body reach the execution input"() {
        when:
        def response = post('{"query":"{ hello }","extensions":{"persistedQuery":{"version":1,"sha256Hash":"abc"},"trace":true}}')

        then:
        response.status() == HttpStatus.OK
        response.body().contains('"hello":"world"')
        SEEN == [[persistedQuery: [version: 1, sha256Hash: 'abc'], trace: true]]
    }

    void "the extensions query parameter of a GET reaches the execution input"() {
        when:
        def response = get('{ hello }', '{"client":{"name":"web"}}')

        then:
        response.status() == HttpStatus.OK
        SEEN == [[client: [name: 'web']]]
    }

    void "the extensions query parameter of a POST without a JSON body reaches the execution input"() {
        when:
        def response = postWithParameters('{ hello }', '{"a":1}')

        then:
        response.status() == HttpStatus.OK
        SEEN == [[a: 1]]
    }

    void "a request without extensions has the empty extensions of graphql-java"() {
        when:
        post('{"query":"{ hello }"}')
        get('{ hello }', null)
        post('{"query":"{ hello }","extensions":null}')
        post('{"query":"{ hello }","extensions":{}}')

        then:
        SEEN == [[:], [:], [:], [:]]
    }

    void "a body that holds the word extensions as a value only has no extensions, and its other members still arrive"() {
        when:
        def response = post('{"query":"query Q { hello }","operationName":"Q","variables":{"note":"\\"extensions\\"","kind":"extensions"}}')

        then:
        response.status() == HttpStatus.OK
        response.body().contains('"hello":"world"')
        SEEN == [[:]]
    }

    void "the member is read under an escaped key, as a JSON parser reads it"() {
        when:
        def response = post('{"query":"{ hello }","\\u0065xtensions":{"x":1}}')

        then:
        response.status() == HttpStatus.OK
        SEEN == [[x: 1]]
    }

    void "extensions that are not a JSON object answer 400 with the error of unparseable variables"() {
        when:
        def responses = [
                post('{"query":"{ hello }","extensions":"text"}'),
                post('{"query":"{ hello }","extensions":[1]}'),
                post('{"query":"{ hello }","extensions":5}'),
                get('{ hello }', '"text"'),
                get('{ hello }', '[1]'),
                get('{ hello }', '{x'),
                postWithParameters('{ hello }', '[1]')]

        then:
        responses.every { it.status() == HttpStatus.BAD_REQUEST }
        responses.every { it.body().contains('"errors"') && !it.body().contains('"data"') }
        SEEN.isEmpty()
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Queries {
        String hello() {
            'world'
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    static class Capture extends SimplePerformantInstrumentation {
        @Override
        InstrumentationState createState(InstrumentationCreateStateParameters parameters) {
            SEEN << new LinkedHashMap<String, Object>(parameters.executionInput.extensions)
            return null
        }
    }

}
