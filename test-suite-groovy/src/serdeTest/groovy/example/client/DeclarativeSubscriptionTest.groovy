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
package example.client

import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import reactor.core.publisher.Flux
import spock.lang.IgnoreIf
import spock.lang.Specification

import java.time.Duration

// the JDK HTTP client has no WebSocket support
@IgnoreIf({ System.getProperty('graphql.test.http-client') == 'jdk' })
@MicronautTest
class DeclarativeSubscriptionTest extends Specification {

    private static final Duration WAIT = Duration.ofSeconds(10)

    @Inject
    TicksClient client

    def 'a publisher method streams the root field and completes with the server'() {
        expect:
        // tag::stream[]
        Flux.from(client.ticks(3)).collectList().block(WAIT) == [1, 2, 3]
        // end::stream[]
    }

    def 'a stream of responses keeps the response of each result'() {
        expect:
        Flux.from(client.responses(2)).collectList().block(WAIT)*.data() == [1, 2]
    }

    def 'each subscription of the stream opens a connection'() {
        given:
        def stream = Flux.from(client.ticks(1))

        expect:
        stream.collectList().block(WAIT) == [1]
        stream.collectList().block(WAIT) == [1]
    }
}
