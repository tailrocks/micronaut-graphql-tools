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
package io.micronaut.graphql.tools.internal.ws

import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.http.HttpRequest
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.websocket.WebSocketSession
import reactor.core.publisher.Mono
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.Future

/**
 * The keep-alive bookkeeping of one connection: the ping that the tick is about to send is recorded before it is written,
 * a message of the client clears it, and a timer that arrives after the close does not survive.
 */
class WsSessionStateSpec extends Specification {

    private static final long MS = Duration.ofMillis(1).toNanos()
    private static final long TIMEOUT = 100 * MS

    WsSessionState state = new WsSessionState(Mock(HttpRequest), Mock(WebSocketSession), Mock(TaskScheduler),
            new GraphQLToolsConfiguration.WsConfiguration())

    def "the first tick records its ping and the connection is dead only a timeout after it"() {
        expect:
        !state.pingOrExpired(0, TIMEOUT)
        !state.pingOrExpired(50 * MS, TIMEOUT)
        !state.pingOrExpired(99 * MS, TIMEOUT)
        state.pingOrExpired(100 * MS, TIMEOUT)
    }

    def "a message after the record clears it, so the next tick records a fresh ping and does not judge the old one"() {
        given: 'the ping at 0 is recorded, then the client answers while the tick is still writing it'
        state.pingOrExpired(0, TIMEOUT)
        state.heard()

        expect: 'the tick at 150 ms finds nothing unanswered, even though the old ping is older than the timeout'
        !state.pingOrExpired(150 * MS, TIMEOUT)

        and: 'the new ping is the oldest one now'
        !state.pingOrExpired(249 * MS, TIMEOUT)
        state.pingOrExpired(250 * MS, TIMEOUT)
    }

    def "a timeout shorter than the interval judges at the next tick and a pong in between saves the connection"() {
        expect: 'ticks every 100 ms, timeout 30 ms'
        !state.pingOrExpired(0, 30 * MS)

        when:
        state.heard()

        then:
        !state.pingOrExpired(100 * MS, 30 * MS)

        when: 'no answer to the ping of 100 ms'
        boolean expired = state.pingOrExpired(200 * MS, 30 * MS)

        then:
        expired
    }

    def "a connection judged dead stays dead for a later tick"() {
        given:
        state.pingOrExpired(0, TIMEOUT)
        state.pingOrExpired(100 * MS, TIMEOUT)

        expect:
        state.pingOrExpired(101 * MS, TIMEOUT)
    }

    def "a message after the connection was judged dead does not revive it"() {
        given:
        state.pingOrExpired(0, TIMEOUT)
        state.pingOrExpired(100 * MS, TIMEOUT)

        when:
        state.heard()

        then:
        state.pingOrExpired(101 * MS, TIMEOUT)
    }

    def "a timer that arrives after the close is cancelled at once"() {
        given:
        Future<?> late = Mock(Future)

        when:
        state.close()
        state.keepAliveTimer(late)

        then:
        1 * late.cancel(false)
    }

    def "the close cancels the timer that is running"() {
        given:
        Future<?> running = Mock(Future)
        state.keepAliveTimer(running)

        when:
        state.close()

        then:
        1 * running.cancel(false)
    }

    def "the reading is held while the answer to a refused operation waits for its thread"() {
        given:
        def session = Stub(WebSocketSession) {
            get(_, _) >> Optional.of(state)
        }
        boolean read = false

        when:
        def release = WsSessionState.holdReading(session)
        Mono.from(state.readGate()).subscribe(null, null, { read = true })

        then:
        !read

        when:
        release.run()

        then:
        read
        state.readGate() == null
    }
}
