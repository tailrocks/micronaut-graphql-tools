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
package io.micronaut.graphql.tools.opentelemetry

import graphql.ExecutionInput
import graphql.GraphQL
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.BeanProvider
import jakarta.inject.Inject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.annotation.ExecuteOn
import io.micronaut.tracing.annotation.NewSpan
import io.micronaut.tracing.annotation.SpanTag
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** The resolvers and the batch loader of the specs: one root resolver, a model with a property, and one loader. */
class OpenTelemetryFixtures {

    static final String SPECS = 'OpenTelemetry.*'

    /** An executor that was shut down, so that it rejects every operation. */
    @Requires(property = 'spec.name', pattern = SPECS)
    @Factory
    static class RejectingExecutor {
        @Bean
        @Singleton
        @Named('tracing-rejecting')
        ExecutorService rejecting() {
            def executor = Executors.newSingleThreadExecutor()
            executor.shutdown()
            executor
        }
    }

    /** One thread, so that a later task runs on the thread that ran the operation. */
    @Requires(property = 'spec.name', pattern = SPECS)
    @Factory
    static class SingleThreadExecutor {
        @Bean(preDestroy = 'shutdown')
        @Singleton
        @Named('tracing-single')
        ExecutorService single() {
            Executors.newSingleThreadExecutor()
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

        String heldThenOutOfMemory() {
            release.await(30, TimeUnit.SECONDS)
            throw new OutOfMemoryError('thrown on purpose')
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

        CompletionStage<String> loadedFailing(DataLoader<Integer, String> loader) {
            return loader.load(1)
        }

        // the only loader of <Long, String>: its batch function throws, so the batch fails synchronously
        CompletionStage<String> loadedBroken(DataLoader<Long, String> loader) {
            return loader.load(1L)
        }

        @NewSpan('resolver.work')
        String traced() {
            return 'traced'
        }

        @ExecuteOn(TaskExecutors.BLOCKING)
        @NewSpan('resolver.hopped')
        String tracedOnExecutor() {
            return 'hopped'
        }

        @NewSpan('resolver.tagged')
        String tagged(@SpanTag('value') String value) {
            return value
        }

        // an OutOfMemoryError is not turned into a field error: it leaves graphql-java on the thread that runs the operation
        String outOfMemory() {
            throw new OutOfMemoryError('thrown on purpose')
        }

        CompletionStage<Book> later() {
            return CompletableFuture.supplyAsync { new Book(title: 'L') }
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    @GraphQLRootResolver
    static class Subscriptions {
        Publisher<String> ticks() {
            return Flux.just('tick')
        }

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
        CompletionStage<String> title(Event event, graphql.schema.DataFetchingEnvironment environment) {
            return environment.<DataLoader<String, String>> getDataLoader('titles').load(event.key)
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    static class BrokenTitles implements MappedBatchLoader<Long, String> {
        @Override
        CompletionStage<Map<Long, String>> load(Set<Long> keys) {
            throw new IllegalStateException('batch threw on purpose')
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Introspected
    static class Book {
        String title
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    static class FailingTitles implements MappedBatchLoader<Integer, String> {
        @Override
        CompletionStage<Map<Integer, String>> load(Set<Integer> keys) {
            return CompletableFuture.supplyAsync { throw new IllegalStateException('batch broke on purpose') }
        }
    }

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    static class Titles implements MappedBatchLoader<String, String> {
        @Override
        @NewSpan('loader.batch')
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            return java.util.concurrent.CompletableFuture.completedFuture(keys.collectEntries { [(it): 'title-' + it] })
        }
    }

}
