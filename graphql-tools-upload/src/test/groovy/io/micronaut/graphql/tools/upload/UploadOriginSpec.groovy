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

/** {@code http.csrf-protection}: a multipart request of a page of another origin runs nothing. */
class UploadOriginSpec extends Specification {

    static final String SPEC_NAME = 'UploadOriginSpec'

    static final List<String> CALLS = Collections.synchronizedList([])

    void "csrf-protection = #check answers an upload with the origin #origin, forwarded for #forwarded, with #status"() {
        given:
        CALLS.clear()
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry()
        registry.merge(new SchemaParser().parse('type Query { ping: String }'))
        // a proxy that rewrites Host, named to Micronaut as its CORS filter wants it too
        def proxied = forwarded == null ? [:] : ['micronaut.server.host-resolution.host-header'    : 'X-Forwarded-Host',
                                                 'micronaut.server.host-resolution.protocol-header': 'X-Forwarded-Proto']
        def context = ApplicationContext.builder(proxied +
                ['spec.name'                                                  : SPEC_NAME,
                 'micronaut.server.host'                                      : '127.0.0.1',
                 'micronaut.server.port'                                      : -1,
                 'micronaut.server.cors.enabled'                              : listed,
                 'micronaut.server.cors.configurations.web.allowed-origins'   : ['https://app.example'],
                 // the server's own refusal of foreign pages on localhost is not what is tested
                 'micronaut.server.cors.localhost-pass-through'               : true,
                 'micronaut.graphql.tools.http.csrf-protection'               : check,
                 'graphql.graphql-ws.enabled'                                 : false,
                 'graphql.graphiql.enabled'                                   : false], 'test')
                .singletons(registry)
                .start()
        def server = context.getBean(EmbeddedServer).start()
        def client = context.createBean(HttpClient, server.URL)
        def body = MultipartBody.builder()
                .addPart('operations', '{"query":"{ ping }"}')
                .addPart('map', '{}')
                .build()
        def request = HttpRequest.POST('/graphql', body).contentType(MediaType.MULTIPART_FORM_DATA_TYPE)
        if (origin != null) {
            request.header('Origin', origin == 'own' ? "http://${server.host}:${server.port}".toString() : origin)
        }

        if (forwarded != null) {
            // what a proxy that rewrites Host sends
            request.header('X-Forwarded-Host', forwarded).header('X-Forwarded-Proto', 'https')
        }

        when:
        int answered
        try {
            answered = client.toBlocking().exchange(request, String).status().code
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
        check | listed | origin                   | forwarded        | status
        false | false  | 'https://other.example'  | null             | 200
        true  | false  | 'https://other.example'  | null             | 403
        true  | true   | 'https://app.example'    | null             | 200
        true  | false  | 'own'                    | null             | 200
        true  | false  | null                     | null             | 200
        true  | false  | 'https://public.example' | 'public.example' | 200
        true  | false  | 'http://public.example'  | 'public.example' | 403
        'yes' | false  | 'https://other.example'  | null             | 403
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
