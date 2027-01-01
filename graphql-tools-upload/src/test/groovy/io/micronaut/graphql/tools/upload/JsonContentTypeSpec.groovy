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
package io.micronaut.graphql.tools.upload

import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.http.HttpRequest
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.http.client.multipart.MultipartBody
import io.micronaut.runtime.server.EmbeddedServer
import jakarta.inject.Singleton
import spock.lang.Specification

/** {@code http.require-json-content-type}: what a page of another origin can post without asking runs nothing. */
class JsonContentTypeSpec extends Specification {

    static final String SPEC_NAME = 'JsonContentTypeSpec'

    static final List<String> CALLS = Collections.synchronizedList([])

    void "require-json-content-type = #required answers a POST of #contentType at #path with #status"() {
        given:
        CALLS.clear()
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry()
        registry.merge(new SchemaParser().parse('type Query { ping: String }'))
        def context = ApplicationContext.builder(
                ['spec.name'                                             : SPEC_NAME,
                 'micronaut.server.host'                                 : '127.0.0.1',
                 'micronaut.server.port'                                 : -1,
                 'micronaut.graphql.tools.http.require-json-content-type': required,
                 'graphql.graphql-ws.enabled'                            : false,
                 'graphql.graphiql.enabled'                              : false], 'test')
                .singletons(registry)
                .start()
        def server = context.getBean(EmbeddedServer).start()
        def client = context.createBean(HttpClient, server.URL)
        def sent = contentType == MediaType.MULTIPART_FORM_DATA_TYPE
                ? MultipartBody.builder().addPart('operations', body).addPart('map', '{}').build() : body

        when:
        int answered
        try {
            answered = client.toBlocking().exchange(HttpRequest.POST(path, sent).contentType(contentType), String).status().code
        } catch (HttpClientResponseException e) {
            answered = e.status.code
        }

        then:
        answered == status
        CALLS == (status == 200 ? ['ping'] : [])

        cleanup:
        client?.close()
        context?.close()

        where:
        required | contentType                        | path                          | body                   | status
        true     | MediaType.TEXT_PLAIN_TYPE          | '/graphql?query=%7Bping%7D'   | 'x'                    | 415
        false    | MediaType.TEXT_PLAIN_TYPE          | '/graphql?query=%7Bping%7D'   | 'x'                    | 200
        true     | MediaType.APPLICATION_JSON_TYPE    | '/graphql'                    | '{"query":"{ ping }"}' | 200
        true     | MediaType.APPLICATION_GRAPHQL_TYPE | '/graphql'                    | '{ ping }'             | 200
        true     | MediaType.MULTIPART_FORM_DATA_TYPE | '/graphql'                    | '{"query":"{ ping }"}' | 200
    }

    void "http.get.enabled = #enabled answers a GET with #status"() {
        given:
        CALLS.clear()
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry()
        registry.merge(new SchemaParser().parse('type Query { ping: String }'))
        def context = ApplicationContext.builder(
                ['spec.name'                             : SPEC_NAME,
                 'micronaut.server.host'                 : '127.0.0.1',
                 'micronaut.server.port'                 : -1,
                 'micronaut.graphql.tools.http.get.enabled': enabled,
                 'graphql.graphql-ws.enabled'            : false,
                 'graphql.graphiql.enabled'              : false], 'test')
                .singletons(registry)
                .start()
        def server = context.getBean(EmbeddedServer).start()
        def client = context.createBean(HttpClient, server.URL)

        when:
        int answered
        String allow = null
        try {
            answered = client.toBlocking().exchange(HttpRequest.GET('/graphql?query=%7Bping%7D'), String).status().code
        } catch (HttpClientResponseException e) {
            answered = e.status.code
            allow = e.response.header('Allow')
        }

        then:
        answered == status
        allow == (status == 405 ? 'POST' : null)
        CALLS == (status == 200 ? ['ping'] : [])

        cleanup:
        client?.close()
        context?.close()

        where:
        enabled | status
        false   | 405
        true    | 200
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        String ping() {
            CALLS << 'ping'
            'pong'
        }
    }
}
