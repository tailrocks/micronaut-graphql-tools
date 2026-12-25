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
package io.micronaut.graphql.tools.internal.protection

import graphql.ExecutionInput
import graphql.GraphQL
import graphql.GraphqlErrorBuilder
import graphql.execution.preparsed.PreparsedDocumentEntry
import graphql.language.Document
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.core.propagation.PropagatedContextElement
import spock.lang.Specification
import spock.util.concurrent.PollingConditions

import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Function

/** The parsed-document cache: concurrent first misses for one text share one parse, and the entry is shared. */
class DocumentCacheSpec extends Specification {

    void "concurrent first misses for one text parse once and share the entry"() {
        given:
        def cache = new DocumentCache(10)
        def parses = new AtomicInteger()
        def started = new CountDownLatch(1)
        def release = new CountDownLatch(1)
        Function<ExecutionInput, PreparsedDocumentEntry> parse = { ExecutionInput input ->
            parses.incrementAndGet()
            started.countDown()
            release.await(10, TimeUnit.SECONDS)
            new PreparsedDocumentEntry(Document.newDocument().build())
        }
        def pool = Executors.newFixedThreadPool(8)
        def asked = new CountDownLatch(7)

        when: 'seven more requests ask for the text while its parse is running'
        def first = pool.submit { cache.getDocumentAsync(ExecutionInput.newExecutionInput('{ a }').build(), parse).get() }
        started.await(10, TimeUnit.SECONDS)
        def others = (1..7).collect {
            pool.submit {
                def entry = cache.getDocumentAsync(ExecutionInput.newExecutionInput('{ a }').build(), parse)
                asked.countDown()
                entry.get()
            }
        }
        // a request that joins the parse has its answer by now; one that parses on its own is stuck in the parse, and the count shows it
        new PollingConditions(timeout: 10, delay: 0.005).eventually { assert asked.count == 0 || parses.get() > 1 }
        release.countDown()
        def entries = [first.get(10, TimeUnit.SECONDS)] + others.collect { it.get(10, TimeUnit.SECONDS) }

        then:
        parses.get() == 1
        entries.every { it.is(entries[0]) }
        cache.size() == 1

        cleanup:
        pool.shutdownNow()
    }

    void "a failed parse is rethrown and not kept"() {
        given:
        def cache = new DocumentCache(10)
        def calls = new AtomicInteger()
        Function<ExecutionInput, PreparsedDocumentEntry> parse = { ExecutionInput input ->
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException('boom')
            }
            new PreparsedDocumentEntry(Document.newDocument().build())
        }
        def input = ExecutionInput.newExecutionInput('{ a }').build()

        when:
        cache.getDocumentAsync(input, parse)

        then:
        thrown(IllegalStateException)

        when:
        def entry = cache.getDocumentAsync(input, parse).get()

        then:
        entry != null
        calls.get() == 2
    }

    void "a later request receives the entry of the first one"() {
        given:
        def cache = new DocumentCache(10)
        Function<ExecutionInput, PreparsedDocumentEntry> parse = { new PreparsedDocumentEntry(Document.newDocument().build()) }

        when:
        def first = cache.getDocumentAsync(ExecutionInput.newExecutionInput('{ a }').build(), parse).get()
        def second = cache.getDocumentAsync(ExecutionInput.newExecutionInput('{ a }').build(), parse).get()

        then:
        first.is(second)
    }

    void "the messages of an invalid document are in the locale of the request that asks"() {
        given:
        def schema = new SchemaGenerator().makeExecutableSchema(new SchemaParser().parse('type Query { a: String }'),
                RuntimeWiring.newRuntimeWiring().build())
        def cached = GraphQL.newGraphQL(schema).preparsedDocumentProvider(new DocumentCache(10)).build()
        def uncached = GraphQL.newGraphQL(schema).build()
        def message = { GraphQL graphQL, Locale locale ->
            graphQL.execute(ExecutionInput.newExecutionInput(query).locale(locale).build()).errors[0].message
        }
        def german = message(uncached, Locale.GERMANY)
        def english = message(uncached, Locale.ENGLISH)

        expect:
        german != english
        [message(cached, Locale.GERMANY), message(cached, Locale.ENGLISH), message(cached, Locale.GERMANY)] == [german, english, german]

        where:
        query << ['{ nothing }', '{ a']
    }

    void "a valid document is parsed once for all locales"() {
        given:
        def cache = new DocumentCache(10)
        def parses = new AtomicInteger()
        Function<ExecutionInput, PreparsedDocumentEntry> parse = {
            parses.incrementAndGet()
            new PreparsedDocumentEntry(Document.newDocument().build())
        }

        when:
        def entries = [Locale.GERMANY, Locale.ENGLISH].collect {
            cache.getDocumentAsync(ExecutionInput.newExecutionInput('{ a }').locale(it).build(), parse).get()
        }

        then:
        parses.get() == 1
        entries[0].is(entries[1])
    }

    void "a request does not take the errors from a parse that runs for another locale"() {
        given:
        def cache = new DocumentCache(10)
        def started = new CountDownLatch(1)
        def release = new CountDownLatch(1)
        Function<ExecutionInput, PreparsedDocumentEntry> parse = { ExecutionInput input ->
            if (input.locale == Locale.GERMANY) {
                started.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
            new PreparsedDocumentEntry(GraphqlErrorBuilder.newError().message(input.locale.language).build())
        }
        def pool = Executors.newSingleThreadExecutor()
        def ask = { Locale locale ->
            cache.getDocumentAsync(ExecutionInput.newExecutionInput('{ a }').locale(locale).build(), parse)
        }

        when:
        def german = pool.submit({ ask(Locale.GERMANY).get(10, TimeUnit.SECONDS) } as Callable<PreparsedDocumentEntry>)
        started.await(10, TimeUnit.SECONDS)
        def english = ask(Locale.ENGLISH)
        release.countDown()

        then:
        english.get(10, TimeUnit.SECONDS).errors*.message == ['en']
        german.get(10, TimeUnit.SECONDS).errors*.message == ['de']

        cleanup:
        release.countDown()
        pool.shutdownNow()
    }

    void "first misses of one valid text in two locales at the same time share the entry that is kept"() {
        given:
        def cache = new DocumentCache(10)
        def started = new CountDownLatch(1)
        def release = new CountDownLatch(1)
        Function<ExecutionInput, PreparsedDocumentEntry> parse = { ExecutionInput input ->
            if (input.locale == Locale.GERMANY) {
                started.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
            new PreparsedDocumentEntry(Document.newDocument().build())
        }
        def pool = Executors.newSingleThreadExecutor()
        def ask = { Locale locale ->
            cache.getDocumentAsync(ExecutionInput.newExecutionInput('{ a }').locale(locale).build(), parse)
        }

        when:
        def german = pool.submit({ ask(Locale.GERMANY).get(10, TimeUnit.SECONDS) } as Callable<PreparsedDocumentEntry>)
        started.await(10, TimeUnit.SECONDS)
        def english = ask(Locale.ENGLISH).get(10, TimeUnit.SECONDS)
        release.countDown()

        then:
        german.get(10, TimeUnit.SECONDS).is(english)
        ask(Locale.ENGLISH).get().is(english)

        cleanup:
        release.countDown()
        pool.shutdownNow()
    }

    static final class Marker implements PropagatedContextElement {
        final int id
        Marker(int id) { this.id = id }
    }

    void "each waiter continues under its own propagated context, not the owner's"() {
        given:
        def cache = new DocumentCache(10)
        def started = new CountDownLatch(1)
        def release = new CountDownLatch(1)
        Function<ExecutionInput, PreparsedDocumentEntry> parse = { ExecutionInput input ->
            started.countDown()
            release.await(10, TimeUnit.SECONDS)
            new PreparsedDocumentEntry(Document.newDocument().build())
        }
        def seen = new ConcurrentHashMap<Integer, Integer>()
        def pool = Executors.newFixedThreadPool(8)
        def waiting = new CountDownLatch(6)
        def request = { int id ->
            pool.submit {
                try (def scope = PropagatedContext.empty().plus(new Marker(id)).propagate()) {
                    def future = cache.getDocumentAsync(ExecutionInput.newExecutionInput('{ a }').build(), parse)
                    def continued = future.thenApply { entry ->
                        seen.put(id, PropagatedContext.get().find(Marker).map { it.id }.orElse(-1))
                        entry
                    }
                    if (id > 0) {
                        waiting.countDown()
                    }
                    continued.get(10, TimeUnit.SECONDS)
                }
            }
        }

        when: 'six waiters have their continuation registered before the owner finishes the parse'
        def futures = [request(0)]
        started.await(10, TimeUnit.SECONDS)
        futures += (1..6).collect { request(it) }
        assert waiting.await(10, TimeUnit.SECONDS)
        release.countDown()
        futures.each { it.get(10, TimeUnit.SECONDS) }

        then:
        seen.size() == 7
        seen.every { id, found -> id == found }

        cleanup:
        pool.shutdownNow()
    }
}
