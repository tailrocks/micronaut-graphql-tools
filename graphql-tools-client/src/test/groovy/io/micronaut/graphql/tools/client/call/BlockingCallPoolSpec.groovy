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
package io.micronaut.graphql.tools.client.call

import io.micronaut.context.ApplicationContext
import io.micronaut.context.env.PropertySource
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.runtime.server.EmbeddedServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * A blocking call waits on the calling thread and does not ask a {@code ForkJoinPool} for compensating threads.
 */
class BlockingCallPoolSpec extends Specification {

    static final int PARALLELISM = 2
    static final int CALLS = 12

    @Shared @AutoCleanup EmbeddedServer serving = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1])
    @Shared @AutoCleanup ApplicationContext context = serving.applicationContext.tap {
        it.environment.addPropertySource(PropertySource.of(['micronaut.http.services.hold.url': "http://localhost:${serving.port}"]))
    }

    @Shared HoldController server = context.getBean(HoldController)
    @Shared HoldClient holdClient = context.getBean(HoldClient)

    @Singleton
    static class HoldClient {
        @Inject
        @GraphQLClient(id = 'hold', endpoint = '/hold')
        GraphQLHttpClient client
    }

    private static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().document('{ a }').build()
    }

    void "a pool of parallelism N runs at most N blocking calls at once"() {
        given:
        server.reset()
        def pool = new ForkJoinPool(PARALLELISM)
        def maxPoolSize = 0

        when: 'the pool is given more blocking calls than its parallelism, and the server holds each request'
        List<Future<Object>> calls = (1..CALLS).collect { pool.submit({ holdClient.client.executeBlocking(query()).data() } as Callable) }
        boolean firstArrived = server.awaitArrivals(PARALLELISM, 30)
        // a pool that compensates for the waiting threads starts the next calls at once; nothing may reach the server in this time
        boolean moreArrived = server.awaitArrivalsBriefly(1, 500)
        maxPoolSize = pool.poolSize
        server.release()
        calls.each { it.get(30, TimeUnit.SECONDS) }

        then:
        firstArrived
        !moreArrived
        server.maxInFlight() == PARALLELISM
        maxPoolSize == PARALLELISM
        pool.poolSize == PARALLELISM

        cleanup:
        server.release()
        pool.shutdownNow()
    }

    void "an interrupted blocking call cancels the call, keeps the interrupt flag and fails with a transport exception"() {
        given:
        server.reset()
        def failure = new CompletableFuture<Throwable>()
        def flag = new CompletableFuture<Boolean>()
        def thread = new Thread({
            try {
                holdClient.client.executeBlocking(query())
                failure.complete(null)
            } catch (Throwable e) {
                flag.complete(Thread.currentThread().interrupted)
                failure.complete(e)
            }
        })

        when:
        thread.start()
        boolean arrived = server.awaitArrivals(1, 30)
        thread.interrupt()
        def thrown = failure.get(30, TimeUnit.SECONDS)

        then:
        arrived
        thrown instanceof GraphQLTransportException
        thrown.message.endsWith('The call was interrupted')
        thrown.cause instanceof InterruptedException
        flag.get()

        cleanup:
        server.release()
        thread.join(5000)
    }
}
