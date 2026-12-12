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
package io.micronaut.graphql.tools.client.upload

import com.sun.net.httpserver.HttpServer
import io.micronaut.context.ApplicationContext
import io.micronaut.core.convert.ConversionService
import io.micronaut.core.io.ResourceResolver
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.Upload
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.http.HttpMethod
import io.micronaut.http.HttpRequest
import io.micronaut.http.bind.DefaultRequestBinderRegistry
import io.micronaut.http.body.MessageBodyHandlerRegistry
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.LoadBalancer
import io.micronaut.http.client.jdk.DefaultJdkHttpClient
import io.micronaut.http.client.jdk.JdkClientSslBuilder
import io.micronaut.http.client.jdk.cookie.CookieDecoder
import io.micronaut.http.codec.MediaTypeCodecRegistry
import io.micronaut.http.cookie.Cookies
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList

class UploadRequestSpec extends Specification {

    static final String DOCUMENT = 'mutation($file: Upload!) { upload(file: $file) }'

    /** Reads no cookies from a request: the JDK transport needs a decoder, and the test sends no cookies. */
    static final CookieDecoder NO_COOKIES = new CookieDecoder() {
        @Override
        Optional<Cookies> decode(HttpRequest<?> request) {
            Optional.empty()
        }

        @Override
        int getOrder() {
            0
        }
    }

    /** One request as the server received it. */
    static class Seen {
        String method
        String contentType
        byte[] body
    }

    /** A stream that records whether the client closed it, and that fails every read when it is set to fail. */
    static class TrackedStream extends InputStream {
        private final InputStream delegate
        private final boolean failing
        boolean closed

        TrackedStream(byte[] content, boolean failing = false) {
            this.delegate = new ByteArrayInputStream(content)
            this.failing = failing
        }

        @Override
        int read() throws IOException {
            byte[] one = new byte[1]
            int count = read(one, 0, 1)
            count == -1 ? -1 : one[0] & 0xff
        }

        @Override
        int read(byte[] buffer, int offset, int length) throws IOException {
            if (failing) {
                throw new IOException('the disk is gone')
            }
            delegate.read(buffer, offset, length)
        }

        @Override
        void close() {
            closed = true
        }
    }

    @Shared List<Seen> seen = new CopyOnWriteArrayList<>()
    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared GraphQLHttpClient.Managed client
    @Shared GraphQLHttpClient.Managed jdkClient
    @Shared HttpClient jdkTransport

    def setupSpec() {
        server.createContext('/graphql') { exchange ->
            def seenRequest = new Seen(method: exchange.requestMethod, contentType: exchange.requestHeaders.getFirst('Content-Type'),
                    body: exchange.requestBody.readAllBytes())
            seen << seenRequest
            byte[] answer = '{"data":{"a":1}}'.getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.sendResponseHeaders(200, answer.length)
            exchange.responseBody.write(answer)
            exchange.close()
        }
        server.start()
        URI endpoint = URI.create("http://127.0.0.1:${server.address.port}/graphql")
        client = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .objectMapper(mapper)
                .build()
        // The JDK transport takes the multipart writer from the application context, as an application does. It gets no cookie decoder
        // of its own: the test classpath has Netty, so the request is a Netty request, whose getCookies is not implemented.
        ConversionService conversion = context.getBean(ConversionService)
        jdkTransport = new DefaultJdkHttpClient(LoadBalancer.fixed(URI.create("http://127.0.0.1:${server.address.port}")), null,
                new DefaultHttpClientConfiguration(), null, null, null, context.getBean(MediaTypeCodecRegistry),
                context.getBean(MessageBodyHandlerRegistry), new DefaultRequestBinderRegistry(conversion), null, conversion,
                new JdkClientSslBuilder(new ResourceResolver()), NO_COOKIES)
        jdkClient = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .httpClient(jdkTransport)
                .objectMapper(mapper)
                .build()
    }

    def cleanupSpec() {
        jdkClient?.close()
        jdkTransport?.close()
        client?.close()
        server.stop(0)
    }

    def setup() {
        seen.clear()
    }

    private GraphQLHttpClient.Managed transport(String name) {
        name == 'jdk' ? jdkClient : client
    }

    private static GraphQLRequest<Map<String, Object>> mutation(Map<String, Object> variables) {
        GraphQLRequest.builder().document(DOCUMENT).operationType(OperationType.MUTATION).variables(variables).build()
    }

    /** The parts of a multipart body: name, then the header lines and the raw content. */
    private static List<Map> parts(Seen request) {
        def boundary = (request.contentType =~ /boundary=("?)([^";]+)\1/)[0][2]
        def text = new String(request.body, StandardCharsets.ISO_8859_1)
        text.split('--' + java.util.regex.Pattern.quote(boundary)).findAll { it.trim() && it.trim() != '--' }.collect { raw ->
            def at = raw.indexOf('\r\n\r\n')
            def head = raw.substring(0, at).trim()
            def content = raw.substring(at + 4)
            if (content.endsWith('\r\n')) {
                content = content.substring(0, content.length() - 2)
            }
            [name    : (head =~ /name="([^"]*)"/)[0][1],
             filename: (head =~ /filename="([^"]*)"/).with { it.find() ? it[0][1] : null },
             type    : (head =~ /(?i)content-type: ([^\r\n]+)/).with { it.find() ? it[0][1].trim() : null },
             content : content.getBytes(StandardCharsets.ISO_8859_1)]
        }
    }

    private Object json(String text) {
        mapper.readValue(text, io.micronaut.core.type.Argument.of(Map, String, Object))
    }

    private static String text(Map part) {
        new String(part.content as byte[], StandardCharsets.UTF_8)
    }

    void "a request without an upload is the JSON body of before"() {
        given:
        def request = GraphQLRequest.builder().document('{ a }').variable('x', 1).build()

        when:
        client.executeBlocking(request)

        then:
        seen.size() == 1
        seen[0].contentType.startsWith('application/json')
        seen[0].body == mapper.writeValueAsBytes(request)
        new String(seen[0].body, StandardCharsets.UTF_8) == '{"query":"{ a }","variables":{"x":1}}'
    }

    void "one file is the operations part, the map part and the file part, in that order"() {
        when:
        client.executeBlocking(mutation([file: Upload.ofBytes('cover.png', 'image/png', [1, 2, 3, 0, 255] as byte[])]))

        then:
        seen.size() == 1
        seen[0].method == 'POST'
        seen[0].contentType.startsWith('multipart/form-data')
        def parts = parts(seen[0])
        parts*.name == ['operations', 'map', '0']
        text(parts[0]) == '{"query":"mutation($file: Upload!) { upload(file: $file) }","variables":{"file":null}}'
        json(text(parts[1])) == [('0'): ['variables.file']]
        parts[2].filename == 'cover.png'
        parts[2].type == 'image/png'
        parts[2].content == [1, 2, 3, 0, 255] as byte[]
    }

    void "several files each get a part and a path in the map"() {
        when:
        client.executeBlocking(mutation([front: Upload.ofBytes('front.txt', 'text/plain', 'front'.bytes),
                                         back : Upload.ofBytes('back.txt', 'text/plain', 'back'.bytes), title: 'T']))

        then:
        def parts = parts(seen[0])
        parts*.name == ['operations', 'map', '0', '1']
        json(text(parts[0])).variables == [front: null, back: null, title: 'T']
        json(text(parts[1])) == [('0'): ['variables.front'], ('1'): ['variables.back']]
        text(parts[2]) == 'front'
        text(parts[3]) == 'back'
        parts[3].filename == 'back.txt'
    }

    void "a file in a nested object and in a list has the path of its position"() {
        when:
        client.executeBlocking(mutation([input: [title: 'T', cover: Upload.ofBytes('c.bin', null, 'cover'.bytes),
                                                 pages: [Upload.ofBytes('p0', 'text/plain', 'zero'.bytes), 'not a file',
                                                         Upload.ofBytes('p2', 'text/plain', 'two'.bytes)]]]))

        then:
        def parts = parts(seen[0])
        parts*.name == ['operations', 'map', '0', '1', '2']
        json(text(parts[0])).variables == [input: [title: 'T', cover: null, pages: [null, 'not a file', null]]]
        json(text(parts[1])) ==
                [('0'): ['variables.input.cover'], ('1'): ['variables.input.pages.0'], ('2'): ['variables.input.pages.2']]
        parts[2].type == 'application/octet-stream'
        [text(parts[2]), text(parts[3]), text(parts[4])] == ['cover', 'zero', 'two']
    }

    void "a path is sent from the disk with its own name or the given name and type"() {
        given:
        Path file = Files.createTempFile('upload-spec', '.csv')
        Files.writeString(file, 'a,b\n1,2\n')

        when:
        client.executeBlocking(mutation([file: Upload.ofPath(file, 'data.csv', 'text/csv')]))
        client.executeBlocking(mutation([file: Upload.ofPath(file)]))

        then:
        def first = parts(seen[0])[2]
        text(first) == 'a,b\n1,2\n'
        first.filename == 'data.csv'
        first.type.startsWith('text/csv')
        parts(seen[1])[2].filename == file.fileName.toString()

        cleanup:
        Files.deleteIfExists(file)
    }

    void "a file that is missing fails before anything is sent"() {
        when:
        client.executeBlocking(mutation([file: Upload.ofPath(Path.of('no-such-file-here.bin'))]))

        then:
        def e = thrown(GraphQLClientException)
        e.code == GraphQLClientException.UPLOAD_ERROR
        seen.empty
    }

    void "a stream is sent with the content that it holds"() {
        when:
        client.executeBlocking(mutation([file: Upload.ofStream('s.txt', 'text/plain', new ByteArrayInputStream('streamed'.bytes), 8)]))

        then:
        text(parts(seen[0])[2]) == 'streamed'
    }

    void "a stream is never sent twice: the second send fails before anything is sent"() {
        given:
        def upload = Upload.ofStream('s.txt', 'text/plain', new ByteArrayInputStream('streamed'.bytes), 8)
        def request = mutation([file: upload])

        when:
        client.executeBlocking(request)
        client.executeBlocking(request)

        then:
        def e = thrown(GraphQLClientException)
        e.code == GraphQLClientException.UPLOAD_ERROR
        e.message.contains('not retried')
        seen.size() == 1
    }

    void "a stream is closed by the client after a successful send"() {
        given:
        def stream = new TrackedStream('streamed'.bytes)

        when:
        transport(via).executeBlocking(mutation([file: Upload.ofStream('s.txt', 'text/plain', stream, 8)]))

        then:
        seen.size() == 1
        text(parts(seen[0])[2]) == 'streamed'
        stream.closed

        where:
        via << ['netty', 'jdk']
    }

    void "a stream whose read fails is closed, and the request fails before anything is sent"() {
        given:
        def stream = new TrackedStream('streamed'.bytes, true)

        when:
        transport(via).executeBlocking(mutation([file: Upload.ofStream('s.txt', 'text/plain', stream, 8)]))

        then:
        def e = thrown(GraphQLClientException)
        e.code == GraphQLClientException.UPLOAD_ERROR
        e.cause instanceof IOException
        stream.closed
        seen.empty

        where:
        via << ['netty', 'jdk']
    }

    void "a stream that holds another number of bytes than its length fails, and is closed"() {
        given:
        def stream = new TrackedStream('streamed'.bytes)

        when:
        transport(via).executeBlocking(mutation([file: Upload.ofStream('s.txt', 'text/plain', stream, 3)]))

        then:
        def e = thrown(GraphQLClientException)
        e.code == GraphQLClientException.UPLOAD_ERROR
        e.message.contains('holds 8 bytes, not the 3')
        stream.closed
        seen.empty

        where:
        via << ['netty', 'jdk']
    }

    void "the same upload at two variable paths is one file part that the map lists at both paths"() {
        given:
        def upload = Upload.ofStream('s.txt', 'text/plain', new ByteArrayInputStream('streamed'.bytes), 8)

        when:
        client.executeBlocking(mutation([a: upload, b: upload]))

        then:
        seen.size() == 1
        def parts = parts(seen[0])
        parts*.name == ['operations', 'map', '0']
        json(text(parts[1])) == [('0'): ['variables.a', 'variables.b']]
        text(parts[2]) == 'streamed'
    }

    void "bytes and a path can be sent again, so a retry is safe"() {
        given:
        def request = mutation([file: Upload.ofBytes('b.txt', 'text/plain', 'again'.bytes)])

        when:
        client.executeBlocking(request)
        client.executeBlocking(request)

        then:
        seen.size() == 2
        text(parts(seen[0])[2]) == 'again'
        text(parts(seen[1])[2]) == 'again'
    }

    void "an upload cannot be sent in the URL of a GET request"() {
        given:
        def request = GraphQLRequest.builder().document('query($file: Upload) { a }').httpMethod(HttpMethod.GET)
                .variable('file', Upload.ofBytes('b.txt', null, 'x'.bytes)).build()

        when:
        client.executeBlocking(request)

        then:
        def e = thrown(GraphQLClientException)
        e.code == GraphQLClientException.UPLOAD_ERROR
        seen.empty
    }

    void "a text that looks like a placeholder stays in the JSON body"() {
        when:
        client.executeBlocking(mutation([note: '\u0000upload:guess:0']))

        then:
        seen[0].contentType.startsWith('application/json')
    }

    void "a file name or a content type that could break the part is rejected"() {
        when:
        Upload.ofBytes(name, type, 'x'.bytes)

        then:
        thrown(IllegalArgumentException)

        where:
        name         | type
        'a"b.txt'    | 'text/plain'
        'a\r\nb.txt' | 'text/plain'
        'a\\b.txt'   | 'text/plain'
        ''           | 'text/plain'
        'ok.txt'     | 'text/plain\r\nX: y'
        'ok.txt'     | 'not a type'
    }
}
