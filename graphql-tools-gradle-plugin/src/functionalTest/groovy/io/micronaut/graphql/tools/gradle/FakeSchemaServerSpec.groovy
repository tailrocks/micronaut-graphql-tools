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
package io.micronaut.graphql.tools.gradle

import com.sun.net.httpserver.HttpExchange
import spock.lang.AutoCleanup
import spock.lang.Specification

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * The fake endpoint of the download specs: a failure of its handler reaches the client as an answer that names the cause, and a long
 * query is read whatever the stack of the thread that serves it.
 */
class FakeSchemaServerSpec extends Specification {

    @AutoCleanup FakeSchemaServer server = new FakeSchemaServer()

    private HttpResponse<String> post(String body) {
        HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(server.url()))
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString())
    }

    def "a handler that throws is answered with 500, and the body names the class, the message and the stack trace"() {
        given:
        server.handler = { HttpExchange exchange, String body -> throw new IllegalStateException('the handler broke') }

        when:
        def response = post('{}')

        then:
        response.statusCode() == 500
        response.body().startsWith('java.lang.IllegalStateException: the handler broke')
        response.body().contains('\tat ')
    }

    def "a query of hundreds of thousands of characters is executed"() {
        given:
        def query = '{ __typename } # ' + 'a' * 300_000

        when:
        def response = post(groovy.json.JsonOutput.toJson([query: query]))

        then:
        response.statusCode() == 200
        response.body() == '{"data":{"__typename":"Query"}}'
    }
}
