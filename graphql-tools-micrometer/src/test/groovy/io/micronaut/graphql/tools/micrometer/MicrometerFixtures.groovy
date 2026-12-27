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
package io.micronaut.graphql.tools.micrometer

import graphql.ExecutionInput
import graphql.GraphQL
import io.micronaut.context.BeanProvider
import jakarta.inject.Inject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import io.micrometer.core.annotation.Timed
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader
import org.dataloader.Try
import org.dataloader.ValueCache
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** The resolvers and the batch loader of the specs: one root resolver, a model with a property, and one loader. */
class MicrometerFixtures {

    static final String SPECS = 'Micrometer.*'

    /** The batch function of {@code sharedLengths} answers when this completes, so that a spec can hold a load open. */
    static volatile CompletableFuture<Void> GATE = CompletableFuture.completedFuture(null)

    /** The batches that {@code sharedLengths} has started. */
    static final AtomicInteger SHARED_BATCHES = new AtomicInteger()

    /** An executor that was shut down, so that it rejects every operation. */
    @Requires(property = 'spec.name', pattern = SPECS)
    @Factory
    static class RejectingExecutor {
        @Bean
        @Singleton
        @Named('metrics-rejecting')
        ExecutorService rejecting() {
            def executor = Executors.newSingleThreadExecutor()
            executor.shutdown()
            executor
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    @GraphQLRootResolver
    static class Query {

        /** What the {@code held} resolver waits for, and what it opens when it returns. */
        static volatile CountDownLatch release
        static volatile CountDownLatch returned

        @Inject
        BeanProvider<GraphQL> graphQL

        /** Runs another operation with a copy of the context of this one. */
        String nested(DataFetchingEnvironment environment) {
            ExecutionInput input = ExecutionInput.newExecutionInput('query Inner { hello }')
                    .operationName('Inner')
                    .graphQLContext({ builder -> builder.of(environment.graphQlContext) })
                    .build()
            return graphQL.get().execute(input).errors.isEmpty() ? 'ran' : 'failed'
        }

        String held() {
            release.await(30, TimeUnit.SECONDS)
            returned.countDown()
            return 'late'
        }

        CompletionStage<String> pending() {
            return new CompletableFuture<String>()
        }

        String hello() {
            return 'world'
        }

        String broken() {
            throw new IllegalStateException('broken on purpose')
        }

        Book book() {
            return new Book(title: 'T')
        }

        CompletionStage<String> loaded(DataLoader<String, String> loader) {
            return loader.load('a')
        }

        // the only loader of <Integer, String>: its batch function throws, so the batch fails
        CompletionStage<String> brokenLoaded(DataLoader<Integer, String> loader) {
            return loader.load(1)
        }

        // the only loader of <Long, String>: its batch function returns a stage that completes exceptionally
        CompletionStage<String> failedLoaded(DataLoader<Long, String> loader) {
            return loader.load(1L)
        }

        // sharedLengths and sharedWidths are the loaders of <String, Integer>: the specs share their caches
        CompletionStage<List<Integer>> shared(List<String> keys, String loader, DataFetchingEnvironment environment) {
            return environment.<DataLoader<String, Integer>> getDataLoader(loader).loadMany(keys)
        }

        @Timed('resolver.timed')
        String timed() {
            return 'timed'
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    @GraphQLRootResolver
    static class Subscriptions {
        // two events, each with one event object whose title comes from the loader
        Publisher<List<Event>> events() {
            return Flux.range(0, 2).map { [new Event(key: 'e' + it)] }
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @GraphQLType
    static class Event {
        String key
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    @GraphQLTypeResolver(Event)
    static class EventResolver {
        CompletionStage<String> title(Event event, DataFetchingEnvironment environment) {
            return environment.<DataLoader<String, String>> getDataLoader('titles').load(event.key)
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Introspected
    static class Book {
        String title
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    static class Titles implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            return java.util.concurrent.CompletableFuture.completedFuture(keys.collectEntries { [(it): 'title-' + it] })
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    static class BrokenTitles implements MappedBatchLoader<Integer, String> {
        @Override
        CompletionStage<Map<Integer, String>> load(Set<Integer> keys) {
            throw new IllegalStateException('broken on purpose')
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    static class FailedTitles implements MappedBatchLoader<Long, String> {
        @Override
        CompletionStage<Map<Long, String>> load(Set<Long> keys) {
            return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException('failed on purpose'))
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    static class SharedLengths implements MappedBatchLoader<String, Integer> {
        @Override
        CompletionStage<Map<String, Integer>> load(Set<String> keys) {
            SHARED_BATCHES.incrementAndGet()
            return GATE.thenApply { keys.collectEntries { [(it): it.length()] } as Map<String, Integer> }
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    static class SharedWidths implements MappedBatchLoader<String, Integer> {
        @Override
        CompletionStage<Map<String, Integer>> load(Set<String> keys) {
            return CompletableFuture.completedFuture(keys.collectEntries { [(it): it.length() * 10] } as Map<String, Integer>)
        }
    }

    /** The application cache of {@code sharedWidths}, used when its entry has {@code value-cache}. */
    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    @Named('sharedWidths')
    static class WidthsCache implements ValueCache<String, Integer> {
        final Map<String, Integer> values = new ConcurrentHashMap<>()

        @Override
        CompletableFuture<Integer> get(String key) {
            values[key] == null ? CompletableFuture.<Integer> failedFuture(new NoSuchElementException(key)) : CompletableFuture.completedFuture(values[key])
        }

        @Override
        CompletableFuture<List<Try<Integer>>> getValues(List<String> keys) {
            CompletableFuture.completedFuture(keys.collect { String key ->
                values[key] == null ? Try.<Integer> failed(new NoSuchElementException(key)) : Try.succeeded(values[key])
            })
        }

        @Override
        CompletableFuture<Integer> set(String key, Integer value) {
            values[key] = value
            CompletableFuture.completedFuture(value)
        }

        @Override
        CompletableFuture<List<Integer>> setValues(List<String> keys, List<Integer> newValues) {
            keys.eachWithIndex { String key, int i -> values[key] = newValues[i] }
            CompletableFuture.completedFuture(newValues)
        }

        @Override
        CompletableFuture<Void> delete(String key) {
            values.remove(key)
            CompletableFuture.<Void> completedFuture(null)
        }

        @Override
        CompletableFuture<Void> clear() {
            values.clear()
            CompletableFuture.<Void> completedFuture(null)
        }
    }

    /** An application listener of the shared caches: it must keep working next to the module's. */
    @Requires(property = 'spec.name', value = 'MicrometerSharedCacheCustomListener')
    @Singleton
    static class CountingListener implements GraphQLSharedLoaderListener {
        static final AtomicInteger MISSES = new AtomicInteger()

        @Override
        void lookup(String loader, int hits, int coalesced, int misses) {
            MISSES.addAndGet(misses)
        }
    }

}
