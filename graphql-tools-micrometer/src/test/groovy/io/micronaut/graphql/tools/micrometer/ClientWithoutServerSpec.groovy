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
package io.micronaut.graphql.tools.micrometer

import com.sun.net.httpserver.HttpServer
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import jakarta.inject.Inject
import jakarta.inject.Singleton
import spock.lang.Specification

/**
 * An application that has the client and this module, and no server: it starts without a schema and records its calls. The task
 * {@code testWithoutServer} runs it on a class path without the server, so this class names no type of the server.
 */
class ClientWithoutServerSpec extends Specification {

    void "an application with only the client and the module starts and records a call"() {
        given:
        HttpServer remote = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
        remote.createContext('/graphql') { exchange ->
            exchange.requestBody.bytes
            byte[] body = '{"data":{"value":1}}'.bytes
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.sendResponseHeaders(200, body.length)
            exchange.responseBody.write(body)
            exchange.close()
        }
        remote.start()
        def meters = new SimpleMeterRegistry()
        ApplicationContext context = ApplicationContext.builder(['spec.name': 'MicrometerClientWithoutServer',
                'micronaut.http.services.remote.url': "http://127.0.0.1:${remote.address.port}".toString()])
                .singletons(meters)
                .start()

        when:
        context.getBean(Caller).client.executeBlocking(GraphQLRequest.builder()
                .document('query Lookup { value }')
                .operationName('Lookup')
                .build())

        then:
        meters.find(GraphQLMetrics.CLIENT_REQUEST_TIMER).tags('operation', 'Lookup', 'outcome', 'success').timer().count() == 1

        cleanup:
        context?.close()
        remote?.stop(0)
    }

    @Requires(property = 'spec.name', value = 'MicrometerClientWithoutServer')
    @Singleton
    static class Caller {
        @Inject
        @GraphQLClient('remote')
        GraphQLHttpClient client
    }
}
