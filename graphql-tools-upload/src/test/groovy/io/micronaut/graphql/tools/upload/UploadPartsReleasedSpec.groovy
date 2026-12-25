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
 * The server holds uploads on disk here, so an upload that nobody releases is a file that stays. After each request, answered or
 * refused, no file is left. Micronaut 5 keeps a part that is no file in memory, whatever the size.
 */
class UploadPartsReleasedSpec extends Specification {

    static final String SPEC_NAME = 'UploadPartsReleasedSpec'

    static final String UPLOAD = '{"query":"mutation ($file: Upload!) { singleUpload(file: $file) }","variables":{"file":null}}'
    static final String MAP = '{"0":["variables.file"]}'
    static final byte[] CONTENT = ('x' * 20_000).getBytes('UTF-8')

    /** The default of {@code micronaut.server.multipart.threshold}: the largest file that a server in mixed mode keeps in memory. */
    static final int MEMORY_THRESHOLD = 10 * 1024 * 1024
    static final int FILE_LIMIT = 12 * 1024 * 1024

    @Shared @TempDir Path parts
    @Shared @AutoCleanup ApplicationContext context
    @Shared @AutoCleanup HttpClient client

    void setupSpec() {
        context = start(['micronaut.server.multipart.disk'    : true,
                         'micronaut.server.multipart.location': parts.toString(),
                         'micronaut.server.max-request-size'  : '20MB',
                         'micronaut.server.multipart.max-file-size': FILE_LIMIT,
                         'micronaut.server.netty.form-max-buffered-bytes': '11MB'])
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

    List<String> earlier

    /** A file that an earlier case left behind is the failure of that case, not of the next one. */
    void setup() {
        earlier = stored()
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
        'a file above the file limit'      | HttpStatus.REQUEST_ENTITY_TOO_LARGE | MediaType.APPLICATION_JSON | { MultipartBody.builder().addPart('operations', UPLOAD).addPart('map', MAP).addPart('0', '0.txt', MediaType.TEXT_PLAIN_TYPE, new byte[FILE_LIMIT + 1]).build() }
    }

    void "no part is left after a successful upload with an unused text part above the memory threshold"() {
        given:
        def body = upload().addPart('spare', 'y' * (MEMORY_THRESHOLD + 1)).build()

        when:
        def response = client.toBlocking().retrieve(HttpRequest.POST('/graphql', body)
                .contentType(MediaType.MULTIPART_FORM_DATA_TYPE).header('Accept', MediaType.APPLICATION_JSON), String)

        then: 'the operation ran'
        response == '{"data":{"singleUpload":"0.txt|20000"}}'

        and:
        new PollingConditions(timeout: 10).eventually {
            assert files() == []
        }
    }

    void "no part is left after the connection is lost in the middle of a file"() {
        given:
        def sender = startUpload(context)

        expect: 'the server holds the beginning of the file on disk'
        new PollingConditions(timeout: 10).eventually {
            assert startsOnDisk().any { it.startsWith('xxxx') }
        }

        when:
        sender.close()

        then:
        new PollingConditions(timeout: 10).eventually {
            assert files() == []
        }

        cleanup:
        sender?.close()
    }

    void "no part is left after the idle limit cuts a sender that stops in the middle of a file"() {
        given:
        def impatient = start(['micronaut.server.multipart.disk'    : true,
                               'micronaut.server.multipart.location': parts.toString(),
                               'micronaut.server.idle-timeout'      : '2s'])
        impatient.getBean(EmbeddedServer).start()
        def sender = startUpload(impatient)
        sender.soTimeout = 30_000

        when: 'the sender stays silent until the server closes the connection'
        sender.inputStream.readAllBytes()

        then:
        new PollingConditions(timeout: 10).eventually {
            assert files() == []
        }

        cleanup:
        sender?.close()
        impatient?.close()
    }

    /** Sends the operations, the map and the beginning of the file, and leaves the rest of the request unsent. */
    private static Socket startUpload(ApplicationContext context) {
        def socket = new Socket('127.0.0.1', context.getBean(EmbeddedServer).port)
        def body = ['--part', 'Content-Disposition: form-data; name="operations"', '', UPLOAD,
                    '--part', 'Content-Disposition: form-data; name="map"', '', MAP,
                    '--part', 'Content-Disposition: form-data; name="0"; filename="0.txt"', 'Content-Type: text/plain', '',
                    'x' * 100_000].join('\r\n')
        def head = ['POST /graphql HTTP/1.1', 'Host: 127.0.0.1', 'Content-Type: multipart/form-data; boundary=part',
                    'Accept: application/json', 'Content-Length: 200000', '', ''].join('\r\n')
        socket.outputStream.write((head + body).getBytes('UTF-8'))
        socket.outputStream.flush()
        socket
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

    /** The files on disk that appeared since the current case started. */
    private List<String> files() {
        stored() - earlier
    }

    /** The beginning of each file of the current case. */
    private List<String> startsOnDisk() {
        files().collect { name -> Files.newInputStream(parts.resolve(name)).withCloseable { new String(it.readNBytes(UPLOAD.length()), 'UTF-8') } }
    }

    private List<String> stored() {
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
