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
package io.micronaut.graphql.tools.client.internal.ws

import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionTimeoutException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubprotocolException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionOverflowException
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.websocket.WebSocketClient
import io.micronaut.websocket.WebSocketSession
import org.reactivestreams.Publisher
import org.reactivestreams.Subscriber
import org.reactivestreams.Subscription
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.io.IOException
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.function.Function

class SubscriptionConnectionSpec extends Specification {

    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared GraphQLCodec codec = context.getBean(GraphQLCodec)

    void "a request of zero fails the subscriber even when results are queued and no demand was signalled"() {
        given:
        def subscriber = Mock(Subscriber)
        def session = Mock(WebSocketSession) {
            isOpen() >> true
            sendAsync(_) >> CompletableFuture.completedFuture(null)
        }
        Function decoder = { node -> new GraphQLResponse([:], true, [], [:], null) }
        def connection = new SubscriptionConnection(null, null, codec, Mock(TaskScheduler), Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, subscriber, new AbandonedHandshakes().endpoint('endpoint'))
        connection.onOpen(session)
        connection.onMessage('{"type":"connection_ack"}')
        connection.onMessage('{"id":"1","type":"next","payload":{"data":{}}}')

        when:
        connection.request(0)

        then:
        1 * subscriber.onError({ it instanceof IllegalArgumentException })
        0 * subscriber.onNext(_)
        0 * subscriber.onComplete()
        1 * session.sendAsync('{"id":"1","type":"complete"}')
        1 * session.close(_)
    }

    void "a request of zero supersedes completion when results are still queued"() {
        given:
        def subscriber = Mock(Subscriber)
        def session = Mock(WebSocketSession) {
            isOpen() >> true
            sendAsync(_) >> CompletableFuture.completedFuture(null)
        }
        Function decoder = { node -> new GraphQLResponse([:], true, [], [:], null) }
        def connection = new SubscriptionConnection(null, null, codec, Mock(TaskScheduler), Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, subscriber, new AbandonedHandshakes().endpoint('endpoint'))
        connection.onOpen(session)
        connection.onMessage('{"type":"connection_ack"}')
        connection.onMessage('{"id":"1","type":"next","payload":{"data":{}}}')
        connection.onMessage('{"id":"1","type":"complete"}')

        when:
        connection.request(0)

        then:
        1 * subscriber.onError({ it instanceof IllegalArgumentException })
        0 * subscriber.onNext(_)
        0 * subscriber.onComplete()
        0 * session.close(_)
    }

    void "cancelling a completed stream while draining its results does not close twice"() {
        given:
        def subscriber = Mock(Subscriber)
        def session = Mock(WebSocketSession) {
            isOpen() >> true
            sendAsync(_) >> CompletableFuture.completedFuture(null)
        }
        Function decoder = { node -> new GraphQLResponse([:], true, [], [:], null) }
        def connection = new SubscriptionConnection(null, null, codec, Mock(TaskScheduler), Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, subscriber, new AbandonedHandshakes().endpoint('endpoint'))
        connection.onOpen(session)
        connection.onMessage('{"type":"connection_ack"}')
        connection.onMessage('{"id":"1","type":"next","payload":{"data":{}}}')

        when:
        connection.onMessage('{"id":"1","type":"complete"}')
        connection.request(1)

        then:
        1 * subscriber.onNext(_) >> { connection.cancel() }
        0 * subscriber.onComplete()
        0 * subscriber.onError(_)
        1 * session.close(_)
    }

    void "a subscriber whose onNext throws is cancelled: complete is sent, the socket closes with 1000 and the queued results are dropped"() {
        given:
        def subscriber = Mock(Subscriber)
        def session = Mock(WebSocketSession) {
            isOpen() >> true
            sendAsync(_) >> CompletableFuture.completedFuture(null)
        }
        Function decoder = { node -> new GraphQLResponse([:], true, [], [:], null) }
        def connection = new SubscriptionConnection(null, null, codec, Mock(TaskScheduler), Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, subscriber, new AbandonedHandshakes().endpoint('endpoint'))
        connection.onOpen(session)
        connection.onMessage('{"type":"connection_ack"}')
        3.times { connection.onMessage('{"id":"1","type":"next","payload":{"data":{}}}') }

        when:
        connection.request(Long.MAX_VALUE)

        then:
        1 * subscriber.onNext(_) >> { throw new IllegalStateException('subscriber failed') }
        0 * subscriber.onNext(_)
        0 * subscriber.onError(_)
        0 * subscriber.onComplete()

        then:
        1 * session.sendAsync('{"id":"1","type":"complete"}')

        then:
        1 * session.close({ it.code == 1000 && it.reason == 'Subscription cancelled' })
    }

    void "a matching complete before acknowledgement is a protocol violation"() {
        given:
        def subscriber = Mock(Subscriber)
        def session = Mock(WebSocketSession) {
            isOpen() >> true
            sendAsync(_) >> CompletableFuture.completedFuture(null)
        }
        Function decoder = { node -> new GraphQLResponse([:], true, [], [:], null) }
        def connection = new SubscriptionConnection(null, null, codec, Mock(TaskScheduler), Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, subscriber, new AbandonedHandshakes().endpoint('endpoint'))
        connection.onOpen(session)

        when:
        connection.onMessage('{"id":"1","type":"complete"}')

        then:
        1 * subscriber.onError({ it instanceof GraphQLSubscriptionException && it.closeCode == 4400 })
        0 * subscriber.onNext(_)
        0 * subscriber.onComplete()
        1 * session.close({ it.code == 4400 && it.reason == 'Invalid message' })
    }

    void "overflowing the pending result queue fails and closes with policy violation"() {
        given:
        def subscriber = Mock(Subscriber)
        def session = Mock(WebSocketSession) {
            isOpen() >> true
            sendAsync(_) >> CompletableFuture.completedFuture(null)
        }
        Function decoder = { node -> new GraphQLResponse([:], true, [], [:], null) }
        def connection = new SubscriptionConnection(null, null, codec, Mock(TaskScheduler), Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, subscriber, new AbandonedHandshakes().endpoint('endpoint'))
        connection.onOpen(session)
        connection.onMessage('{"type":"connection_ack"}')
        def next = '{"id":"1","type":"next","payload":{"data":{}}}'

        when:
        64.times { connection.onMessage(next) }

        then:
        0 * subscriber.onError(_)
        0 * subscriber.onNext(_)
        0 * subscriber.onComplete()
        0 * session.close(_)

        when:
        connection.onMessage(next)

        then:
        1 * subscriber.onError({ it instanceof GraphQLSubscriptionOverflowException && it.code == 'subscription-overflow' && it.closeCode == 1008 && it.message.contains('64') })
        0 * subscriber.onNext(_)
        0 * subscriber.onComplete()
        1 * session.close({ it.code == 1008 && it.reason == 'Pending result limit exceeded' })
    }

    void "a subscription can drain exactly its pending result limit and continue"() {
        given:
        def subscriber = Mock(Subscriber)
        def session = Mock(WebSocketSession) {
            isOpen() >> true
            sendAsync(_) >> CompletableFuture.completedFuture(null)
        }
        Function decoder = { node -> new GraphQLResponse([:], true, [], [:], null) }
        def connection = new SubscriptionConnection(null, null, codec, Mock(TaskScheduler), Duration.ofSeconds(5), null, 2, 'init', 'subscribe', decoder, subscriber, new AbandonedHandshakes().endpoint('endpoint'))
        connection.onOpen(session)
        connection.onMessage('{"type":"connection_ack"}')
        def next = '{"id":"1","type":"next","payload":{"data":{}}}'

        when:
        2.times { connection.onMessage(next) }
        connection.request(2)
        connection.onMessage(next)
        connection.request(1)

        then:
        3 * subscriber.onNext(_)
        0 * subscriber.onError(_)
        0 * subscriber.onComplete()
        0 * session.close(_)
    }

    void "pings that the peer never reads fail and close at the pong backlog limit"() {
        given:
        def subscriber = Mock(Subscriber)
        def session = Mock(WebSocketSession) {
            isOpen() >> true
            sendAsync('{"type":"pong"}') >> new CompletableFuture()
            sendAsync({ it != '{"type":"pong"}' }) >> CompletableFuture.completedFuture(null)
        }
        Function decoder = { node -> new GraphQLResponse([:], true, [], [:], null) }
        def connection = new SubscriptionConnection(null, null, codec, Mock(TaskScheduler), Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, subscriber, new AbandonedHandshakes().endpoint('endpoint'))
        connection.onOpen(session)
        connection.onMessage('{"type":"connection_ack"}')

        when:
        SubscriptionConnection.MAX_PENDING_PONGS.times { connection.onMessage('{"type":"ping"}') }

        then:
        0 * subscriber.onError(_)
        0 * session.close(_)

        when:
        connection.onMessage('{"type":"ping"}')

        then:
        1 * subscriber.onError({ it instanceof GraphQLSubscriptionException && it.closeCode == 1008 && it.message.contains('pong') })
        1 * session.close({ it.code == 1008 && it.reason == 'Pending pong limit exceeded' })
    }

    void "pings that the peer reads never reach the pong backlog limit"() {
        given:
        def subscriber = Mock(Subscriber)
        def session = Mock(WebSocketSession) {
            isOpen() >> true
            sendAsync(_) >> CompletableFuture.completedFuture(null)
        }
        Function decoder = { node -> new GraphQLResponse([:], true, [], [:], null) }
        def connection = new SubscriptionConnection(null, null, codec, Mock(TaskScheduler), Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, subscriber, new AbandonedHandshakes().endpoint('endpoint'))
        connection.onOpen(session)
        connection.onMessage('{"type":"connection_ack"}')

        when:
        (SubscriptionConnection.MAX_PENDING_PONGS * 3).times { connection.onMessage('{"type":"ping"}') }

        then:
        0 * subscriber.onError(_)
        0 * session.close(_)
    }

    void "a pong echoes the ping payload and carries no payload key when the ping has none"() {
        given:
        def sent = []
        def session = Mock(WebSocketSession) {
            isOpen() >> true
            sendAsync(_) >> { args -> sent << args[0]; CompletableFuture.completedFuture(null) }
        }
        Function decoder = { node -> new GraphQLResponse([:], true, [], [:], null) }
        def connection = new SubscriptionConnection(null, null, codec, Mock(TaskScheduler), Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, Mock(Subscriber), new AbandonedHandshakes().endpoint('endpoint'))
        connection.onOpen(session)
        connection.onMessage('{"type":"connection_ack"}')

        when:
        connection.onMessage('{"type":"ping","payload":{"trace":"abc"}}')
        connection.onMessage('{"type":"ping"}')

        then:
        def pongs = sent.findAll { it.startsWith('{"type":"pong"') }
        pongs.size() == 2
        codec.writeTree(codec.readTree(pongs[0]).get('payload')) == '{"trace":"abc"}'
        codec.readTree(pongs[1]).get('payload') == null
    }

    void "a pong echoes a non-object ping payload and omits the payload key for an explicit null and for a ping longer than 64 KiB"() {
        given:
        def sent = []
        def session = Mock(WebSocketSession) {
            isOpen() >> true
            sendAsync(_) >> { args -> sent << args[0]; CompletableFuture.completedFuture(null) }
        }
        Function decoder = { node -> new GraphQLResponse([:], true, [], [:], null) }
        def connection = new SubscriptionConnection(null, null, codec, Mock(TaskScheduler), Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, Mock(Subscriber), new AbandonedHandshakes().endpoint('endpoint'))
        connection.onOpen(session)
        connection.onMessage('{"type":"connection_ack"}')

        when:
        connection.onMessage(ping)

        then:
        sent.findAll { it.startsWith('{"type":"pong"') } == [expectedPong]

        where:
        ping                                        | expectedPong
        '{"type":"ping","payload":"plain"}'         | '{"type":"pong","payload":"plain"}'
        '{"type":"ping","payload":null}'            | '{"type":"pong"}'
        '{"type":"ping","payload":[1,"a",null]}'    | '{"type":"pong","payload":[1,"a",null]}'
        '{"type":"ping","payload":42}'              | '{"type":"pong","payload":42}'
        '{"type":"ping","payload":true}'            | '{"type":"pong","payload":true}'
        pingOfLength(64 * 1024)                     | pingOfLength(64 * 1024).replace('ping', 'pong')
        pingOfLength(64 * 1024 + 1)                 | '{"type":"pong"}'
    }

    private static String pingOfLength(int length) {
        String empty = '{"type":"ping","payload":""}'
        '{"type":"ping","payload":"' + 'x' * (length - empty.length()) + '"}'
    }

    void "a handshake that names the subprotocol that the server answered fails with that subprotocol"() {
        when:
        def e = Failures.handshake(new IllegalStateException(
                "Invalid subprotocol. Actual: ${actual}. Expected one of: graphql-transport-ws"))

        then:
        e instanceof GraphQLSubprotocolException
        e.offered == 'graphql-transport-ws'
        e.negotiated == negotiated

        where:
        actual       | negotiated
        'graphql-ws' | 'graphql-ws'
        'null'       | ''
    }

    void "a handshake whose message names a non-101 status fails with that status"() {
        when:
        def e = Failures.handshake(new IllegalStateException('Invalid handshake response getStatus: 404 Not Found'))

        then:
        def t = e as GraphQLTransportException
        t.status == 404
        t.message == '[transport-error] The server did not upgrade the connection to a WebSocket: Invalid handshake response getStatus: 404 Not Found'
    }

    void "a failure with no handshake message is a transport failure"() {
        when:
        def e = Failures.handshake(new IOException('Connection reset by peer'))

        then:
        e instanceof GraphQLTransportException
        e.status == GraphQLTransportException.NO_STATUS
        e.message == '[transport-error] The connection failed: Connection reset by peer'
    }

    void "a subscriber that cancels in onSubscribe starts no handshake and schedules no timer"() {
        given:
        def client = Mock(WebSocketClient)
        def scheduler = Mock(TaskScheduler)
        Function decoder = { node -> null }
        def connection = new SubscriptionConnection(client, null, codec, scheduler, Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, Mock(Subscriber), new AbandonedHandshakes().endpoint('endpoint'))
        connection.cancel()

        when:
        connection.start()

        then:
        0 * scheduler._
        0 * client._
    }

    void "a handshake that opens after the handshake timeout is closed with 4408 and sends nothing, whether it subscribed before or after the timeout (#order)"() {
        given:
        Runnable timeout = null
        Subscriber handshake = null
        def scheduler = Mock(TaskScheduler) {
            schedule(_, _) >> { args -> timeout = args[1]; null }
        }
        def client = Mock(WebSocketClient) {
            connect(_, _) >> { args -> ({ Subscriber s -> handshake = s } as Publisher) }
        }
        def subscriber = Mock(Subscriber)
        def transport = Mock(Subscription)
        def request = io.micronaut.http.HttpRequest.GET('/subscriptions')
        def session = Mock(WebSocketSession) { isOpen() >> true }
        Function decoder = { node -> null }
        def connection = new SubscriptionConnection(client, request, codec, scheduler, Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, subscriber, new AbandonedHandshakes().endpoint('endpoint'))
        connection.start()

        when:
        if (order == 'subscribed first') {
            handshake.onSubscribe(transport)
            timeout.run()
        } else {
            timeout.run()
            handshake.onSubscribe(transport)
        }

        then: "the stream fails with the timeout, once"
        1 * subscriber.onError({ it instanceof GraphQLConnectionTimeoutException })
        0 * subscriber._

        when: "the transport opens the socket after the timeout"
        request.getAttribute(HandshakeAbandonment.ATTRIBUTE, HandshakeAbandonment).get().opened(session)

        then: "the socket is closed with the timeout code, and no message is sent"
        1 * session.close({ it.code == 4408 })
        0 * session.sendAsync(_)
        0 * subscriber._

        where:
        order << ['subscribed first', 'timed out first']
    }

    void "a handshake still pending after the grace period of a timeout is cancelled, and one that completes before it is not (#outcome)"() {
        given:
        List<Runnable> tasks = []
        def grace = Mock(java.util.concurrent.ScheduledFuture)
        def scheduler = Mock(TaskScheduler) {
            schedule(_, _) >> { args -> tasks << args[1]; tasks.size() == 1 ? null : grace }
        }
        Subscriber handshake = null
        def client = Mock(WebSocketClient) {
            connect(_, _) >> { args -> ({ Subscriber s -> handshake = s } as Publisher) }
        }
        def subscriber = Mock(Subscriber)
        def transport = Mock(Subscription)
        def request = io.micronaut.http.HttpRequest.GET('/subscriptions')
        def session = Mock(WebSocketSession) { isOpen() >> true }
        Function decoder = { node -> null }
        def connection = new SubscriptionConnection(client, request, codec, scheduler, Duration.ofSeconds(5), null, 64, 'init', 'subscribe', decoder, subscriber, new AbandonedHandshakes().endpoint('endpoint'))
        connection.start()
        handshake.onSubscribe(transport)
        tasks[0].run()

        expect: "the grace timer is scheduled after the timeout"
        tasks.size() == 2

        when:
        if (outcome == 'expired') {
            tasks[1].run()
        } else {
            request.getAttribute(HandshakeAbandonment.ATTRIBUTE, HandshakeAbandonment).get().opened(session)
            handshake.onNext(Mock(GraphQLWsEndpoint))
            tasks[1].run()
        }

        then:
        (outcome == 'expired' && AbandonedHandshakes.CANCEL_CLOSES_THE_CONNECT ? 1 : 0) * transport.cancel()
        (outcome == 'expired' ? 0 : 1) * session.close({ it.code == 4408 })
        (outcome == 'expired' ? 0 : 1) * grace.cancel(false)

        where:
        outcome << ['expired', 'completed']
    }
}
