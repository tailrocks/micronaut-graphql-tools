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
package io.micronaut.graphql.tools.client.registry

import io.micronaut.context.ApplicationContext
import spock.lang.Timeout

import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * When the registry creates a client, how often, and what a client does once the application context is closed.
 */
@Timeout(60)
class GraphQLHttpClientsLifecycleSpec extends ClientServerSpec {

    private static final String CLOSED = 'The GraphQLHttpClients registry is closed with its application context: no client is created'
    private static final String CLOSED_CALL = 'The client of the GraphQLHttpClients registry is closed with its application context; a call after that is not sent'

    private static List race(int threads, Closure<?> action) {
        def pool = Executors.newFixedThreadPool(threads)
        try {
            def ready = new CountDownLatch(threads)
            def go = new CountDownLatch(1)
            def futures = (0..<threads).collect { int i ->
                pool.submit({ ready.countDown(); go.await(); action(i) } as Callable)
            }
            ready.await()
            go.countDown()
            futures*.get(30, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
    }

    private boolean refusesCalls(client) {
        try {
            client.executeBlocking(query())
            false
        } catch (IllegalStateException e) {
            e.message == CLOSED_CALL
        }
    }

    private static boolean refusesLookup(GraphQLHttpClients clients) {
        try {
            clients.forService('shop-c')
            false
        } catch (IllegalStateException e) {
            e.message == CLOSED
        }
    }

    private static void awaitParked(Collection<Thread> threads) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (threads.any { it.state == Thread.State.RUNNABLE || it.state == Thread.State.NEW } && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
    }

    void "the registry creates nothing at startup, for the registry or for the named clients"() {
        given:
        def context = start(['registry.counting': 'true', 'micronaut.graphql.tools.client.clients.shop-a.service-id': 'shop-a'])
        def transport = context.getBean(CountingTransport)

        expect:
        transport.lookups().empty

        when:
        def clients = context.getBean(GraphQLHttpClients)

        then:
        transport.lookups().empty

        when:
        clients.forService('shop-a')

        then:
        transport.lookups() == ['shop-a']

        cleanup:
        context.close()
    }

    void "threads that ask for one key at once get one client, and one transport lookup is made for it"() {
        given:
        def context = start(['registry.counting': 'true'])
        def transport = context.getBean(CountingTransport)
        def clients = context.getBean(GraphQLHttpClients)

        when:
        def results = race(32) { clients.forService('shop-a', '/raced') }

        then:
        results.every { it.is(results[0]) }
        transport.lookups() == ['shop-a']

        cleanup:
        context.close()
    }

    void "threads that ask for several keys at once make one lookup for each key"() {
        given:
        def context = start(['registry.counting': 'true'])
        def transport = context.getBean(CountingTransport)
        def clients = context.getBean(GraphQLHttpClients)

        when:
        def results = race(32) { int i -> clients.forService('shop-a', "/raced/${i % 4}") }

        then:
        Collections.newSetFromMap(new IdentityHashMap()).tap { addAll(results) }.size() == 4
        (0..<32).every { results[it].is(results[it % 4]) }
        transport.lookups() == ['shop-a'] * 4

        cleanup:
        context.close()
    }

    void "a failed creation is not cached, and it does not block the other keys"() {
        given:
        def context = start(['registry.counting': 'true'])
        def clients = context.getBean(GraphQLHttpClients)

        when:
        race(8) { clients.forService('bad') }

        then:
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause.message == MOVE

        expect:
        clients.forService('shop-a').is(clients.forService('shop-a'))

        cleanup:
        context.close()
    }

    void "the registry and its clients close with the application context"() {
        given:
        def context = start()
        def clients = context.getBean(GraphQLHttpClients)
        def client = clients.forService('shop-a')
        client.executeBlocking(query())
        int requests = seen.count()

        when:
        context.close()
        clients.forService('shop-a')

        then:
        def cached = thrown(IllegalStateException)
        cached.message == CLOSED

        when:
        clients.forService('shop-b', '/never-created')

        then:
        def fresh = thrown(IllegalStateException)
        fresh.message == CLOSED

        when:
        client.executeBlocking(query())

        then:
        def blocking = thrown(IllegalStateException)
        blocking.message == CLOSED_CALL
        seen.count() == requests
    }

    void "an asynchronous call of a client after the close fails the future and sends nothing"() {
        given:
        def context = start()
        def client = context.getBean(GraphQLHttpClients).forService('shop-a')
        int requests = seen.count()

        when:
        context.close()
        client.executeAsync(query()).get(5, TimeUnit.SECONDS)

        then:
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause instanceof IllegalStateException
        e.cause.message == CLOSED_CALL
        seen.count() == requests
    }

    void "a session of a client after the close sends nothing"() {
        given:
        def context = start()
        def session = context.getBean(GraphQLHttpClients).forService('shop-a').newSession()
        int requests = seen.count()

        when:
        context.close()
        session.executeBlocking(query())

        then:
        thrown(IllegalStateException)
        seen.count() == requests
    }

    void "the observers are fetched outside the lock of the registry, so an observer that waits for another key does not deadlock"() {
        given: 'the first observer that is created waits for another thread to create the client of another key'
        def context = start(['registry.hook': 'true'])
        def clients = context.getBean(GraphQLHttpClients)
        def first = new AtomicBoolean()
        def otherFinished = new AtomicReference<Boolean>()
        context.getBean(FetchHook).set({
            if (first.compareAndSet(false, true)) {
                def other = Thread.startDaemon { clients.forService('shop-b') }
                other.join(TimeUnit.SECONDS.toMillis(5))
                otherFinished.set(!other.alive)
            }
        } as Runnable)

        when:
        def client = clients.forService('shop-a')

        then:
        otherFinished.get() == true
        client.is(clients.forService('shop-a'))
        clients.forService('shop-b').is(clients.forService('shop-b'))

        cleanup:
        context.close()
    }

    void "a lookup that was past its first check when the close came creates no client"() {
        given: 'eight lookups parked between their first check and the lock of the registry'
        def context = start(['registry.hook': 'true', 'registry.counting': 'true'])
        def transport = context.getBean(CountingTransport)
        def clients = context.getBean(GraphQLHttpClients)
        def arrived = new CountDownLatch(8)
        def proceed = new CountDownLatch(1)
        context.getBean(FetchHook).set({
            arrived.countDown()
            proceed.await(30, TimeUnit.SECONDS)
        } as Runnable)
        def pool = Executors.newFixedThreadPool(8)
        def racers = (0..<8).collect { int i ->
            CompletableFuture.supplyAsync({
                try {
                    clients.forService('shop-a', "/parked/$i")
                } catch (IllegalStateException e) {
                    e
                }
            }, pool)
        }
        assert arrived.await(10, TimeUnit.SECONDS)

        when: 'the context closes, and then the lookups go on'
        context.close()
        proceed.countDown()
        def outcomes = racers*.get(30, TimeUnit.SECONDS)

        then:
        outcomes.every { it instanceof IllegalStateException && it.message == CLOSED }
        transport.lookups().empty

        cleanup:
        proceed.countDown()
        pool.shutdownNow()
    }

    void "a lookup that races the close creates no client after it, and every client either fails to resolve or refuses calls"() {
        given: 'one creation parked inside the registry, holding its lock, with the close and eight more lookups queued behind it'
        def context = start(['registry.counting': 'true'])
        def transport = context.getBean(CountingTransport)
        def clients = context.getBean(GraphQLHttpClients)
        def entered = new CountDownLatch(1)
        def release = new CountDownLatch(1)
        transport.holdNextLookup(entered, release)
        List<Thread> threads = new CopyOnWriteArrayList<>()
        def pool = Executors.newFixedThreadPool(10, { Runnable r -> new Thread(r).tap { daemon = true; threads << it } })

        when:
        def held = CompletableFuture.supplyAsync({ clients.forService('shop-a', '/held') }, pool)
        assert entered.await(10, TimeUnit.SECONDS)
        def closing = CompletableFuture.runAsync({ context.close() }, pool)
        def racers = (0..<8).collect { int i ->
            CompletableFuture.supplyAsync({
                try {
                    clients.forService('shop-a', "/race/$i")
                } catch (IllegalStateException e) {
                    e
                }
            }, pool)
        }
        awaitParked(threads)
        release.countDown()
        closing.get(30, TimeUnit.SECONDS)
        int lookupsAtClose = transport.lookups().size()
        def outcomes = racers*.get(30, TimeUnit.SECONDS)
        def heldClient = held.get(30, TimeUnit.SECONDS)

        then: 'a lookup that comes after the close is refused, so it asks for no transport'
        transport.lookups().size() == lookupsAtClose
        outcomes.every { it instanceof IllegalStateException ? it.message == CLOSED : true }
        transport.lookups().size() == 1 + outcomes.count { !(it instanceof Throwable) }

        and: 'a client that was created before the close refuses its calls'
        ([heldClient] + outcomes.findAll { !(it instanceof Throwable) }).every { refusesCalls(it) }

        and: 'the registry stays closed'
        refusesLookup(clients)

        cleanup:
        release.countDown()
        pool.shutdownNow()
    }
}
