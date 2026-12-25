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
package io.micronaut.graphql.tools.execution

import graphql.ExecutionResult
import graphql.GraphQLContext
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.internal.observer.RequestObserver
import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.dataloader.DataLoaderFactory
import org.intellij.lang.annotations.Language
import spock.util.concurrent.PollingConditions

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A future that a resolver returned belongs to the application, which can hand the same one to many operations: an
 * operation that times out or whose client leaves ends at once and leaves that future alone.
 */
class ApplicationFutureSpec extends AbstractSpec {

    static final String SPEC_NAME = 'ApplicationFutureSpec'

    static volatile CompletableFuture<String> SHARED
    static volatile DataLoader<String, String> LOADER
    static final AtomicInteger CALLS = new AtomicInteger()
    static final AtomicInteger ENDS = new AtomicInteger()

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  shared: String
  sharedOnExecutor: String
  loaded: String
}
"""

    void setup() {
        SHARED = new CompletableFuture<>()
        LOADER = DataLoaderFactory.newDataLoader({ keys -> SHARED.thenApply { value -> [value] } } as BatchLoader<String, String>)
        CALLS.set(0)
        ENDS.set(0)
    }

    private void start(Map config = [:]) {
        startContext(SCHEMA, SPEC_NAME, config)
    }

    private void awaitCalls(int expected) {
        new PollingConditions(timeout: 5, delay: 0.005).eventually { assert CALLS.get() == expected }
    }

    private CompletableFuture<String> returned(String field) {
        field == 'loaded' ? LOADER.load('key') : SHARED
    }

    void "a client that leaves leaves the future of #field to the operation that stays"() {
        given:
        start()
        def first = invokeAsync("{ $field }").toFuture()
        awaitCalls(1)
        def second = invokeAsync("{ $field }").toFuture()
        awaitCalls(2)
        def future = returned(field)
        if (field == 'loaded') {
            LOADER.dispatch()
        }

        when:
        first.cancel(true)

        then: 'the observer of the cancelled operation is told at once, not when the future completes'
        new PollingConditions(timeout: 5).eventually { assert ENDS.get() == 1 }
        !future.done

        when:
        SHARED.complete('value')

        then:
        second.get(5, TimeUnit.SECONDS).data == [(field): 'value']

        where:
        field << ['shared', 'sharedOnExecutor', 'loaded']
    }

    void "a timeout leaves the future of #field to an operation that is still within its time"() {
        given:
        start('micronaut.graphql.tools.execution.timeout': '3s')
        def first = invokeAsync("{ $field }").toFuture()
        awaitCalls(1)
        Thread.sleep(2000)
        def second = invokeAsync("{ $field }").toFuture()
        awaitCalls(2)
        def future = returned(field)
        if (field == 'loaded') {
            LOADER.dispatch()
        }

        when:
        ExecutionResult timedOut = first.get(5, TimeUnit.SECONDS)

        then: 'the answer and the end of the observer do not wait for the future'
        timedOut.errors[0].extensions.code == 'EXECUTION_TIMEOUT'
        new PollingConditions(timeout: 5).eventually { assert ENDS.get() == 1 }
        !future.done

        when:
        SHARED.complete('value')

        then:
        second.get(5, TimeUnit.SECONDS).data == [(field): 'value']

        where:
        field << ['shared', 'sharedOnExecutor', 'loaded']
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    static class Ends implements RequestObserver {
        @Override
        Object start(GraphQLContext context) {
            this
        }

        @Override
        void end(Object token, String operationName, String operationType, ExecutionResult result, Throwable failure,
                 GraphQLContext context) {
            ENDS.incrementAndGet()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        CompletionStage<String> shared() {
            CALLS.incrementAndGet()
            SHARED
        }

        @ExecuteOn('application-futures')
        CompletionStage<String> sharedOnExecutor() {
            CALLS.incrementAndGet()
            SHARED
        }

        CompletionStage<String> loaded() {
            def loaded = LOADER.load('key')
            CALLS.incrementAndGet()
            loaded
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Factory
    static class Pools {
        @Bean(preDestroy = 'shutdownNow')
        @Singleton
        @Named('application-futures')
        ExecutorService pool() {
            Executors.newFixedThreadPool(2)
        }
    }
}
