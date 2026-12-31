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
package example.cancel

import io.micronaut.context.ApplicationContext
import io.micronaut.core.type.Argument
import io.micronaut.inject.qualifiers.Qualifiers
import io.micronaut.json.JsonMapper
import io.micronaut.runtime.server.EmbeddedServer
import spock.lang.AutoCleanup
import spock.lang.Specification
import spock.util.concurrent.PollingConditions

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * A client that closes its connection: no resolver that has not started yet starts, behind {@code @ExecuteOn} or in an
 * operation that still waits for its executor. JVM only.
 */
class NoFieldAfterDisconnectSpec extends Specification {

    @AutoCleanup
    ApplicationContext context

    EmbeddedServer server

    void setup() {
        NoFieldAfterDisconnectFixtures.reset()
    }

    void cleanup() {
        NoFieldAfterDisconnectFixtures.gate.countDown()
    }

    private void start(Map config = [:]) {
        context = ApplicationContext.run(['micronaut.server.port': -1] + config, NoFieldAfterDisconnectFixtures.ENVIRONMENT)
        server = context.getBean(EmbeddedServer).start()
    }

    private ExecutorService pool(String name) {
        context.getBean(ExecutorService, Qualifiers.byName(name))
    }

    void "a disconnect while an @ExecuteOn field runs stops the fields after it: #query"() {
        given:
        start()
        ExecutorService hop = pool('cancel-hop')

        when:
        Socket socket = send(query)
        assert NoFieldAfterDisconnectFixtures.called.await(10, TimeUnit.SECONDS)
        socket.close()
        assert NoFieldAfterDisconnectFixtures.channel.closeFuture().await(10, TimeUnit.SECONDS)
        NoFieldAfterDisconnectFixtures.gate.countDown()
        // the first marker runs after the method and what continues on its thread, the second after the hop it queued
        2.times { hop.submit {}.get(10, TimeUnit.SECONDS) }

        then:
        NoFieldAfterDisconnectFixtures.calls.findAll { it != 'cancelStays' } == ['hopParent']

        where:
        query << ['{ hopParent { syncChild asyncChild hopChild } }',
                  '{ cancelStays hopParent { syncChild asyncChild hopChild } }']
    }

    void "with cancel-on-disconnect off the fields after a disconnect still run"() {
        given:
        start('micronaut.graphql.tools.http.cancel-on-disconnect': false)
        ExecutorService hop = pool('cancel-hop')

        when:
        Socket socket = send('{ hopParent { syncChild asyncChild hopChild } }')
        assert NoFieldAfterDisconnectFixtures.called.await(10, TimeUnit.SECONDS)
        socket.close()
        NoFieldAfterDisconnectFixtures.gate.countDown()

        then:
        new PollingConditions(timeout: 10).eventually {
            assert NoFieldAfterDisconnectFixtures.calls.toSorted() == ['asyncChild', 'hopChild', 'hopParent', 'syncChild']
        }
    }

    void "a connected client gets the fields after an @ExecuteOn field"() {
        given:
        start()
        NoFieldAfterDisconnectFixtures.gate.countDown()
        NoFieldAfterDisconnectFixtures.stays.complete('stays')

        when:
        Socket socket = send('{ hopParent { syncChild asyncChild hopChild } }')

        then:
        new PollingConditions(timeout: 10).eventually {
            assert NoFieldAfterDisconnectFixtures.calls.toSorted() == ['asyncChild', 'hopChild', 'hopParent', 'syncChild']
        }

        cleanup:
        socket?.close()
    }

    void "an operation that waits for its executor is not run when its client has gone"() {
        given:
        start('micronaut.graphql.tools.execution.executor': 'cancel-ops')
        pool('cancel-ops')
        ThreadPoolExecutor ops = NoFieldAfterDisconnectFixtures.ops
        ops.submit { NoFieldAfterDisconnectFixtures.gate.await() }

        when:
        Socket socket = send('mutation { queuedWrite }')
        new PollingConditions(timeout: 10).eventually { assert ops.queue.size() == 1 }
        socket.close()
        assert NoFieldAfterDisconnectFixtures.channel.closeFuture().await(10, TimeUnit.SECONDS)
        NoFieldAfterDisconnectFixtures.gate.countDown()
        ops.submit {}.get(10, TimeUnit.SECONDS)

        then:
        NoFieldAfterDisconnectFixtures.calls == []
    }

    void "the answer of a timeout is a code and a message, without a path, a location or data"() {
        given:
        start('micronaut.graphql.tools.execution.timeout': '300ms')

        when:
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("${server.URL}/graphql"))
                        .header('Content-Type', 'application/json')
                        .POST(HttpRequest.BodyPublishers.ofString('{"query":"{ cancelStays }"}'))
                        .build(), HttpResponse.BodyHandlers.ofString())

        then:
        response.statusCode() == 200
        context.getBean(JsonMapper).readValue(response.body(), Argument.mapOf(String, Object)) == [
                errors: [[message   : 'The operation did not finish within PT0.3S and was cancelled.',
                          locations : [],
                          extensions: [code: 'EXECUTION_TIMEOUT', classification: 'DataFetchingException']]],
                data  : null]
    }

    private Socket send(String query) {
        byte[] body = """{"query":"$query"}""".toString().getBytes('UTF-8')
        Socket socket = new Socket(server.host, server.port)
        socket.outputStream.write(("POST /graphql HTTP/1.1\r\nHost: ${server.host}\r\nContent-Type: application/json\r\n"
                + "Content-Length: ${body.length}\r\n\r\n").toString().getBytes('US-ASCII'))
        socket.outputStream.write(body)
        socket.outputStream.flush()
        socket
    }
}
