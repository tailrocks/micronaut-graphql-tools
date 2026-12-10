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
import graphql.schema.DataFetchingEnvironment
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.error.GraphQLExceptionContext
import io.micronaut.graphql.tools.error.GraphQLExceptionMapper
import graphql.GraphQLError
import io.micronaut.graphql.tools.internal.observer.BatchObserver
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.function.Supplier

/** The batch observer seam: the handle is taken once per loader at startup, and a batch is observed only with the timing key on. */
class BatchTimingSpec extends AbstractSpec {

    static final String SPEC = 'BatchTimingSpec'
    static final List<String> HANDLES = Collections.synchronizedList([])
    static final List<String> OBSERVED = Collections.synchronizedList([])
    static final List<Throwable> MAPPED = Collections.synchronizedList([])
    static final List<List<String>> BATCHES = Collections.synchronizedList([])

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  subscription: Subscription
}
type Query { items(count: Int!): [Item!]! }
type Subscription { watched(count: Int!, events: Int!): [Item!]! }
type Item { id: ID! name: String broken: String failed: String }
"""

    void setup() {
        HANDLES.clear()
        OBSERVED.clear()
        BATCHES.clear()
        MAPPED.clear()
    }

    private ExecutionResult run(String query) {
        Mono.from(applicationContext.getBean(GraphQLInvocation).invoke(new GraphQLInvocationData(query, null, [:]), null, null)).block()
    }

    void "with the timing on a handle is taken once per loader and each batch is observed once"() {
        given:
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def first = run('{ items(count: 3) { name } }')
        def second = run('{ items(count: 2) { name } }')

        then:
        first.data.items*.name == ['n0', 'n1', 'n2']
        second.data.items*.name == ['n0', 'n1']
        HANDLES.sort() == ['brokenLoader', 'failedLoader', 'nameLoader']
        OBSERVED == ['nameLoader', 'nameLoader']
    }

    void "with the timing off no handle is taken and no batch is observed"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = run('{ items(count: 3) { name } }')

        then:
        result.data.items*.name == ['n0', 'n1', 'n2']
        HANDLES.isEmpty()
        OBSERVED.isEmpty()
    }

    void "a loader used by a subscription event is observed once per batch"() {
        given:
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def result = run('subscription { watched(count: 2, events: 2) { name } }')
        def events = Flux.from(result.<Publisher<ExecutionResult>> getData()).collectList().block()

        then:
        events.size() == 2
        events.every { it.errors.isEmpty() }
        events.every { it.data.watched*.name == ['n0', 'n1'] }
        BATCHES.size() >= 2
        OBSERVED == BATCHES.collect { 'nameLoader' }
    }

    void "a failing batch is observed and its exception reaches graphql-java unchanged"() {
        given:
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def result = run('{ items(count: 1) { broken } }')

        then:
        OBSERVED == ['brokenLoader']
        result.errors.size() == 1
        result.errors[0].message == 'mapped: broken on purpose'
        MAPPED.size() == 1
        MAPPED[0].class == BatchFailure
        MAPPED[0].message == 'broken on purpose'
        MAPPED[0].cause == null
    }

    void "a batch whose stage fails is observed and its exception reaches graphql-java unchanged"() {
        given:
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def result = run('{ items(count: 1) { failed } }')

        then:
        OBSERVED == ['failedLoader']
        result.errors.size() == 1
        result.errors[0].message == 'mapped: failed on purpose'
        MAPPED.size() == 1
        MAPPED[0].class == BatchFailure
        MAPPED[0].message == 'failed on purpose'
        MAPPED[0].cause == null
    }

    static class BatchFailure extends RuntimeException {
        BatchFailure(String message) {
            super(message)
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    static class BatchFailureMapper implements GraphQLExceptionMapper<BatchFailure> {
        @Override
        GraphQLError map(BatchFailure exception, GraphQLExceptionContext context) {
            MAPPED << exception
            context.newError().message('mapped: ' + exception.message).build()
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    static class Observer implements BatchObserver {
        @Override
        BatchObserver.Handle forLoader(String loader) {
            HANDLES << loader
            return new BatchObserver.Handle() {
                @Override
                <T> CompletionStage<T> observe(Supplier<CompletionStage<T>> batch) {
                    OBSERVED << loader
                    return batch.get()
                }
            }
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    static class NameLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            BATCHES << new ArrayList<>(keys)
            CompletableFuture.completedFuture(keys.collect { 'n' + it })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    static class BrokenLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            throw new BatchFailure('broken on purpose')
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    static class FailedLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            CompletableFuture.failedFuture(new BatchFailure('failed on purpose'))
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        List<Item> items(int count) {
            (0..<count).collect { new Item(id: it.toString()) }
        }

        Publisher<List<Item>> watched(int count, int events) {
            Flux.range(0, events).map { (0..<count).collect { new Item(id: it.toString()) } }
        }
    }

    @GraphQLType
    static class Item {
        String id
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @GraphQLTypeResolver(Item)
    static class ItemResolver {
        CompletionStage<String> name(Item item, DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader('nameLoader').load(item.id)
        }

        CompletionStage<String> broken(Item item, DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader('brokenLoader').load(item.id)
        }

        CompletionStage<String> failed(Item item, DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader('failedLoader').load(item.id)
        }
    }

}
