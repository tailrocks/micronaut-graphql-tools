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

import graphql.ExecutionResult
import graphql.ExecutionResultImpl
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.http.HttpMethod
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono
import spock.lang.Specification

/**
 * The synthetic request reads like the request of a client for a contributor, whichever HttpRequestFactory the test classpath has.
 * The Netty HTTP client is on the test classpath of this module, as it is on the one of an application that injects a client:
 * the static HttpRequest factories return its request, whose cookie accessors are not implemented.
 */
class GraphQLTesterRequestSpec extends Specification {

    HttpRequest<?> seen

    GraphQLTester tester = new GraphQLTester(new GraphQLInvocation() {
        @Override
        Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            seen = httpRequest
            Mono.just(ExecutionResultImpl.newExecutionResult().data([a: 1]).build())
        }
    })

    void "a contributor reads the cookies of the request without an exception"() {
        when:
        tester.request('{ a }').header('Cookie', 'session=abc').execute()

        then:
        seen.cookies != null
        seen.cookies.all != null
        seen.cookies.findCookie('missing').empty
        seen.headers.get('Cookie') == 'session=abc'
    }

    void "a contributor reads the headers, the path, the method and the attributes"() {
        when:
        tester.request('{ a }').header('X-User', 'alice').header('Accept', 'application/json').context('tenant', 't1').execute()

        then:
        seen.headers.get('X-User') == 'alice'
        seen.headers.accept().collect { it.toString() } == ['application/json']
        seen.path == '/graphql'
        seen.uri.toString() == '/graphql'
        seen.method == HttpMethod.POST
        seen.getAttribute(GraphQLTester.CONTEXT_ATTRIBUTE, Map).get() == [tenant: 't1']
        seen.attributes.contains(GraphQLTester.CONTEXT_ATTRIBUTE)
        seen.parameters.isEmpty()
        seen.body.isPresent()
    }
}
