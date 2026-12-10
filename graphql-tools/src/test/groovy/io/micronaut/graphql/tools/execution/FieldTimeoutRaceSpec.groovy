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
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import reactor.core.publisher.Mono

import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.BlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The field timeout is claimed on the timer thread, so a resolver that completes while the failure is queued cannot win. */
class FieldTimeoutRaceSpec extends AbstractSpec {

    static final String SPEC_NAME = 'FieldTimeoutRaceSpec'
    static final HeldExecutor HELD = new HeldExecutor()
    static volatile CompletableFuture<String> SLOW = new CompletableFuture<>()

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  slow: String
}
"""

    void setup() {
        SLOW = new CompletableFuture<>()
        HELD.tasks.clear()
    }

    void "a resolver that completes after the timer fired but before the queued failure runs does not deliver its value"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.field-timeout': '50ms',
                                         'micronaut.graphql.tools.execution.executor': 'held'])

        when:
        def future = Mono.from(applicationContext.getBean(GraphQLInvocation)
                .invoke(new GraphQLInvocationData('{ slow }', null, [:]), null, null)).toFuture()
        HELD.take().run()
        Runnable fail = HELD.take()
        SLOW.complete('late value')
        fail.run()
        ExecutionResult result = future.get(5, TimeUnit.SECONDS)

        then:
        result.data == [slow: null]
        result.errors*.extensions.code == ['FIELD_TIMEOUT']
    }

    static class HeldExecutor extends AbstractExecutorService {
        final BlockingQueue<Runnable> tasks = new LinkedBlockingQueue<>()

        Runnable take() {
            Runnable task = tasks.poll(5, TimeUnit.SECONDS)
            assert task != null: 'the executor of the operations got no task'
            task
        }

        @Override
        void execute(Runnable command) {
            tasks.add(command)
        }

        @Override
        void shutdown() {
        }

        @Override
        List<Runnable> shutdownNow() {
            []
        }

        @Override
        boolean isShutdown() {
            false
        }

        @Override
        boolean isTerminated() {
            false
        }

        @Override
        boolean awaitTermination(long timeout, TimeUnit unit) {
            true
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Factory
    static class HeldExecutors {
        @Bean
        @Singleton
        @Named('held')
        ExecutorService held() {
            HELD
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        CompletionStage<String> slow() { SLOW }
    }
}
