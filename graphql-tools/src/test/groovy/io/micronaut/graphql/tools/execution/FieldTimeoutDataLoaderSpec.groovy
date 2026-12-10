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
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.intellij.lang.annotations.Language
import reactor.core.publisher.Mono
import spock.util.concurrent.PollingConditions

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.TimeUnit

/**
 * A field timeout on a field that waits for a batch loader. The timer starts when the field is fetched, so a batch that is
 * dispatched only after a sibling of the same level has been fetched is part of the wait: the field times out although its
 * batch is quick. The late batch result is dropped and the batch still runs.
 */
class FieldTimeoutDataLoaderSpec extends AbstractSpec {

    static final String SPEC_NAME = 'FieldTimeoutDataLoaderSpec'
    static final String ENTRIES = 'micronaut.graphql.tools.execution.field-timeouts'
    static final List<List<String>> BATCHES = Collections.synchronizedList([])

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  items(count: Int!): [Item!]!
}

type Item {
  id: ID!
  name: String
  slowSibling: String
}
"""

    void setup() {
        BATCHES.clear()
    }

    // the invocation creates the registry of the execution, which holds the batch loaders
    private ExecutionResult run(String query) {
        Mono.from(applicationContext.getBean(GraphQLInvocation).invoke(new GraphQLInvocationData(query, null, [:]), null, null))
                .toFuture().get(5, TimeUnit.SECONDS)
    }

    void "a batch-backed field that is quick still times out when a sibling of its level delays the dispatch"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(ENTRIES + '[Item.name]'): '150ms'])

        when:
        def result = run('{ items(count: 1) { name slowSibling } }')

        then:
        result.data == [items: [[name: null, slowSibling: 'slow']]]
        result.errors.size() == 1
        result.errors[0].path == ['items', 0, 'name']
        result.errors[0].extensions.code == 'FIELD_TIMEOUT'

        and: 'the batch is still dispatched and runs; its late value is dropped'
        new PollingConditions(timeout: 5).eventually { assert BATCHES == [['0']] }
    }

    void "the same batch-backed field is returned when the timeout is longer than the dispatch delay"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(ENTRIES + '[Item.name]'): '10s'])

        when:
        def result = run('{ items(count: 1) { name slowSibling } }')

        then:
        result.errors.isEmpty()
        result.data == [items: [[name: 'n0', slowSibling: 'slow']]]
        BATCHES == [['0']]
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class NameLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            BATCHES << new ArrayList<String>(keys)
            CompletableFuture.completedFuture(keys.collect { 'n' + it })
        }
    }

    @GraphQLType
    static class Item {
        String id
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        List<Item> items(int count) {
            (0..<count).collect { new Item(id: it.toString()) }
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLTypeResolver(Item)
    static class ItemFields {
        CompletionStage<String> name(Item item, DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader('nameLoader').load(item.id)
        }

        // a synchronous sibling of the same level: it holds the level's dispatch until it returns
        String slowSibling(Item item) {
            Thread.sleep(600)
            'slow'
        }
    }
}
