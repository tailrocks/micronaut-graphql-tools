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

import spock.lang.AutoCleanup
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

import static io.micronaut.graphql.tools.client.testing.RequestMatcher.operation

/** A reply that blocks holds up neither the server nor other replies: functions run on virtual threads. */
class StubServerConcurrencySpec extends Specification {

    @AutoCleanup GraphQLStubServer server = GraphQLStubServer.start('/graphql')

    void "a reply function runs on a virtual thread"() {
        given:
        def virtual = new ConcurrentLinkedQueue<Boolean>()
        server.replyWith(Reply.data('{}'))
        server.on(RequestMatcher.any()).thenAnswer { request -> virtual << Thread.currentThread().virtual; Reply.data('{}') }

        when:
        Wire.post(server.endpoint)

        then:
        virtual.toList() == [true]
    }

    void "#blocked blocked replies do not hold up the next request"() {
        given:
        def release = new CountDownLatch(1)
        server.on(operation('Block')).thenAnswer { request -> release.await(60, TimeUnit.SECONDS); Reply.data('{"blocked":false}') }
        server.on(operation('Fast')).thenData('{"fast":true}')

        when:
        def pending = (1..blocked).collect { Wire.sendAsync('POST', server.endpoint, '{"operationName":"Block"}') }
        server.awaitRequests(blocked, Duration.ofSeconds(20))
        def fast = Wire.post(server.endpoint, '{"operationName":"Fast"}')

        then:
        fast.body == '{"data":{"fast":true}}'
        pending.every { !it.done }

        when:
        release.countDown()
        def answers = pending*.get(30, TimeUnit.SECONDS)

        then:
        answers*.body.unique() == ['{"data":{"blocked":false}}']
        server.requests.size() == blocked + 1

        where:
        blocked << [5, 64]
    }
}
