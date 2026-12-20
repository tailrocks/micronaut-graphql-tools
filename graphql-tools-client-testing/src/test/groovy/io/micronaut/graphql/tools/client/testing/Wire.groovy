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
package io.micronaut.graphql.tools.client.testing

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletableFuture

/** Sends requests to a stub server with the JDK client, so that the specs see the wire and not a client library. */
final class Wire {

    static final HttpClient CLIENT = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()

    /** What came back: the status, the header lines by lower-case name and the body. */
    static record Answer(int status, Map<String, List<String>> headers, String body) {
        String header(String name) { headers[name.toLowerCase()]?.first() }
    }

    static final String QUERY = '{"query":"query GetOrder { order { id } }","operationName":"GetOrder","variables":{"id":"1"}}'

    static Answer post(URI uri, String body = QUERY, Map<String, String> headers = [:]) {
        send('POST', uri, body, headers)
    }

    static Answer postBytes(URI uri, byte[] body) {
        CLIENT.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
                HttpResponse.BodyHandlers.ofString()).with { answer(it) }
    }

    /** Sends the request line as given, which the HTTP client would refuse or normalize, over a plain socket; the body is empty. */
    static Answer raw(int port, String requestLine) {
        new Socket('127.0.0.1', port).withCloseable { socket ->
            socket.soTimeout = 10_000
            socket.outputStream.write("${requestLine}\r\nHost: 127.0.0.1:${port}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes('UTF-8'))
            socket.outputStream.flush()
            def text = new String(socket.inputStream.readAllBytes(), 'UTF-8')
            def split = text.indexOf('\r\n\r\n')
            new Answer(text.split(' ')[1].toInteger(), [:], split < 0 ? '' : text.substring(split + 4))
        }
    }

    static Answer send(String method, URI uri, String body = '', Map<String, String> headers = [:], Duration timeout = Duration.ofSeconds(10)) {
        CLIENT.send(request(method, uri, body, headers, timeout), HttpResponse.BodyHandlers.ofString()).with { answer(it) }
    }

    static CompletableFuture<Answer> sendAsync(String method, URI uri, String body = QUERY, Map<String, String> headers = [:]) {
        CLIENT.sendAsync(request(method, uri, body, headers, Duration.ofSeconds(30)), HttpResponse.BodyHandlers.ofString()).thenApply { answer(it) }
    }

    private static Answer answer(HttpResponse<String> response) {
        new Answer(response.statusCode(), response.headers().map().collectEntries { name, values -> [(name): values] }, response.body())
    }

    private static HttpRequest request(String method, URI uri, String body, Map<String, String> headers, Duration timeout) {
        def builder = HttpRequest.newBuilder(uri).timeout(timeout)
        headers.each { name, value -> builder.header(name, value) }
        builder.method(method, body.empty && method != 'POST' ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)).build()
    }
}
