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

import io.micrometer.core.annotation.Timed
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux

import java.util.concurrent.CompletionStage

/** The resolvers and the batch loader of the specs: one root resolver, a model with a property, and one loader. */
class MicrometerFixtures {

    static final String SPECS = 'Micrometer.*'

    @Requires(property = 'spec.name', pattern = SPECS)
    @Singleton
    @GraphQLRootResolver
    static class Query {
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

}
