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
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.http.client.multipart.MultipartBody
import io.micronaut.http.multipart.CompletedFileUpload
import io.micronaut.runtime.server.EmbeddedServer
import jakarta.inject.Singleton
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir
import spock.util.concurrent.PollingConditions

import java.nio.file.Files
import java.nio.file.Path

/**
 * The server holds every received part on disk here, so a part that nobody releases is a file that stays. After each request,
 * answered or refused, no file is left.
 */
class UploadPartsReleasedSpec extends Specification {

    static final String SPEC_NAME = 'UploadPartsReleasedSpec'

    static final String UPLOAD = '{"query":"mutation ($file: Upload!) { singleUpload(file: $file) }","variables":{"file":null}}'
    static final String MAP = '{"0":["variables.file"]}'
    static final byte[] CONTENT = ('x' * 20_000).getBytes('UTF-8')

    @Shared @TempDir Path parts
    @Shared @AutoCleanup ApplicationContext context
    @Shared @AutoCleanup HttpClient client

    void setupSpec() {
        context = start(['micronaut.server.multipart.disk'    : true,
                         'micronaut.server.multipart.location': parts.toString()])
        client = connect(context)
    }

    private static ApplicationContext start(Map properties) {
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry()
        registry.merge(new SchemaParser().parse('''
scalar Upload
schema { query: Query mutation: Mutation }
type Query { ping: String }
type Mutation { singleUpload(file: Upload!): String! }
'''))
        ApplicationContext.builder(
                ['spec.name'                          : SPEC_NAME,
                 'micronaut.server.host'              : '127.0.0.1',
                 'micronaut.server.port'              : -1,
                 'graphql.graphql-ws.enabled'         : false,
                 'graphql.graphiql.enabled'           : false] + properties, 'test')
                .singletons(registry)
                .start()
    }

    private static HttpClient connect(ApplicationContext context) {
        context.createBean(HttpClient, context.getBean(EmbeddedServer).start().URL)
    }

    void "no part is left after #why"() {
        when:
        def status = post(client, body.call(), accept)

        then:
        status == expected

        and:
        new PollingConditions(timeout: 10).eventually {
            assert files() == []
        }

        where:
        why                                | expected                  | accept                      | body
        'a valid upload'                   | HttpStatus.OK             | MediaType.APPLICATION_JSON  | { upload().build() }
        'a valid upload and an unused file' | HttpStatus.OK            | MediaType.APPLICATION_JSON  | { file(upload(), 'spare').build() }
        'an unused part that is no file'   | HttpStatus.OK             | MediaType.APPLICATION_JSON  | { upload().addPart('spare', 'y' * 20_000).build() }
        'a request without operations'     | HttpStatus.BAD_REQUEST    | MediaType.APPLICATION_JSON  | { file(MultipartBody.builder().addPart('map', MAP), '0').build() }
        'operations that are no JSON'      | HttpStatus.BAD_REQUEST    | MediaType.APPLICATION_JSON  | { file(MultipartBody.builder().addPart('operations', '{').addPart('map', MAP), '0').build() }
        'a batch of operations'            | HttpStatus.BAD_REQUEST    | MediaType.APPLICATION_JSON  | { file(MultipartBody.builder().addPart('operations', '[' + UPLOAD + ']').addPart('map', MAP), '0').build() }
        'a part sent twice'                | HttpStatus.BAD_REQUEST    | MediaType.APPLICATION_JSON  | { upload().addPart('map', MAP).build() }
        'a media type that is not served'  | HttpStatus.NOT_ACCEPTABLE | MediaType.TEXT_HTML         | { upload().build() }
    }

    /** A part that two owners released made a request of this size, now and then, end without a response. */
    void "every upload of a long row of large files is answered"() {
        given: 'the default of the server, which keeps a part in memory'
        def memory = start([:])
        def sender = connect(memory)
        def large = ('x' * 900_000).getBytes('UTF-8')

        expect:
        (1..400).every {
            post(sender, MultipartBody.builder().addPart('operations', UPLOAD).addPart('map', MAP)
                    .addPart('0', '0.txt', MediaType.TEXT_PLAIN_TYPE, large).build(), MediaType.APPLICATION_JSON) == HttpStatus.OK
        }

        cleanup:
        sender?.close()
        memory?.close()
    }

    private static MultipartBody.Builder upload() {
        file(MultipartBody.builder().addPart('operations', UPLOAD).addPart('map', MAP), '0')
    }

    private static MultipartBody.Builder file(MultipartBody.Builder builder, String name) {
        builder.addPart(name, name + '.txt', MediaType.TEXT_PLAIN_TYPE, CONTENT)
    }

    private static HttpStatus post(HttpClient client, MultipartBody body, String accept) {
        try {
            client.toBlocking().exchange(HttpRequest.POST('/graphql', body)
                    .contentType(MediaType.MULTIPART_FORM_DATA_TYPE).header('Accept', accept), String).status()
        } catch (HttpClientResponseException e) {
            e.status
        }
    }

    private List<String> files() {
        Files.walk(parts).withCloseable { paths -> paths.filter { Files.isRegularFile(it) }.map { it.fileName.toString() }.toList() }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Resolvers {
        String ping() { 'pong' }

        String singleUpload(CompletedFileUpload file) { file.filename + '|' + file.bytes.length }
    }
}
