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
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import reactor.core.publisher.Mono
import spock.util.concurrent.PollingConditions

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * A field timeout is delivered on the operation's executor first. With one worker that a sibling resolver blocks, the
 * timed-out answer is queued behind the blocked work, so it is delivered only after the worker is released. The assertions
 * are about order: the answer is not done while the worker is blocked, and it is done once the worker is released.
 */
class FieldTimeoutExecutorSpec extends AbstractSpec {

    static final String SPEC_NAME = 'FieldTimeoutExecutorSpec'
    static final CountDownLatch ENTERED = new CountDownLatch(1)
    static final CountDownLatch RELEASE = new CountDownLatch(1)
    static volatile ThreadPoolExecutor WORKER

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  slow: String
  blocker: String
}
"""

    void "a timed-out field answer waits for the single worker of the operations that a sibling blocks"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.field-timeouts[Query.slow]': '100ms',
                                         'micronaut.graphql.tools.execution.executor': 'single'])
        def future = Mono.from(applicationContext.getBean(GraphQLInvocation)
                .invoke(new GraphQLInvocationData('{ slow blocker }', null, [:]), null, null)).toFuture()

        when: 'the sibling has blocked the only worker, and the timer of the slow field has fired'
        assert ENTERED.await(5, TimeUnit.SECONDS): 'the blocking sibling never ran'
        // the fired timer submits its answer to the worker: it waits in the queue behind the blocked sibling, or it is already done
        new PollingConditions(timeout: 5, delay: 0.005).eventually { assert !WORKER.queue.isEmpty() || future.isDone() }

        then: 'its answer is queued behind the blocked worker'
        !future.isDone()

        when: 'the worker is released'
        RELEASE.countDown()
        ExecutionResult result = future.get(10, TimeUnit.SECONDS)

        then:
        result.data == [slow: null, blocker: 'released']
        result.errors*.extensions.code == ['FIELD_TIMEOUT']
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Factory
    static class SingleWorker {
        @Bean
        @Singleton
        @Named('single')
        ExecutorService single() {
            WORKER = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<Runnable>())
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        CompletionStage<String> slow() { new CompletableFuture<String>() }

        String blocker() {
            ENTERED.countDown()
            RELEASE.await(10, TimeUnit.SECONDS)
            'released'
        }
    }
}
