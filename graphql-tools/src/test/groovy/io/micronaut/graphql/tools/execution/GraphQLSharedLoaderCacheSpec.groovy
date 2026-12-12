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
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader
import org.intellij.lang.annotations.Language
import reactor.core.publisher.Mono

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.atomic.AtomicInteger

/** Dropping entries of a shared batch loader cache by loader name. */
class GraphQLSharedLoaderCacheSpec extends AbstractSpec {

    static final String SPEC = 'GraphQLSharedLoaderCacheSpec'

    static final AtomicInteger CATEGORY = new AtomicInteger()
    static final AtomicInteger BRAND = new AtomicInteger()
    static final AtomicInteger TENANT = new AtomicInteger()

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  category(p: String, keys: [String!]!): [String]
  brand(p: String, keys: [String!]!): [String]
  tenant(p: String, keys: [String!]!): [String]
}
"""

    static final Map CONFIG = [
            'micronaut.graphql.tools.execution.shared-data-loaders.category-loader.scope'   : 'global',
            'micronaut.graphql.tools.execution.shared-data-loaders.category-loader.max-size': 10,
            'micronaut.graphql.tools.execution.shared-data-loaders.brand-loader.scope'      : 'global',
            'micronaut.graphql.tools.execution.shared-data-loaders.brand-loader.max-size'   : 10,
            'micronaut.graphql.tools.execution.shared-data-loaders.tenant-loader.scope'     : 'partitioned',
            'micronaut.graphql.tools.execution.shared-data-loaders.tenant-loader.max-size'  : 10,
    ]

    void setup() {
        CATEGORY.set(0)
        BRAND.set(0)
        TENANT.set(0)
    }

    private GraphQLSharedLoaderCache cache() {
        applicationContext.getBean(GraphQLSharedLoaderCache)
    }

    private ExecutionResult get(String field, String partition, String... keys) {
        def list = keys.collect { '"' + it + '"' }.join(', ')
        Mono.from(applicationContext.getBean(GraphQLInvocation).invoke(
                new GraphQLInvocationData("query(\$p: String) { ${field}(p: \$p, keys: [${list}]) }".toString(), null, [p: partition]), null, null)).block()
    }

    void "invalidate drops one key and leaves the others cached"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)
        get('category', 'x', 'a', 'b')
        assert CATEGORY.get() == 1

        when:
        cache().invalidate('categoryLoader', 'a')
        def result = get('category', 'x', 'a', 'b')

        then:
        result.errors.isEmpty()
        result.data.category == ['a#2', 'b#1']
        CATEGORY.get() == 2
    }

    void "invalidate takes several keys"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)
        get('category', 'x', 'a', 'b', 'c')

        when:
        cache().invalidate('categoryLoader', ['a', 'c'])
        def result = get('category', 'x', 'a', 'b', 'c')

        then:
        result.data.category == ['a#2', 'b#1', 'c#2']
    }

    void "invalidate takes an immutable collection that rejects a null query"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)
        get('category', 'x', 'a', 'b', 'c')

        when:
        cache().invalidate('categoryLoader', List.of('a', 'c'))
        def result = get('category', 'x', 'a', 'b', 'c')

        then:
        result.data.category == ['a#2', 'b#1', 'c#2']
    }

    void "invalidate rejects a collection that holds a null key"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        cache().invalidate('categoryLoader', Arrays.asList('a', null))

        then:
        thrown(IllegalArgumentException)
    }

    void "invalidateAll of a loader empties that loader only"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)
        get('category', 'x', 'a')
        get('brand', 'x', 'a')

        when:
        cache().invalidateAll('categoryLoader')

        then:
        get('category', 'x', 'a').data.category == ['a#2']
        get('brand', 'x', 'a').data.brand == ['a#1']
    }

    void "invalidateAll without a name empties every shared loader"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)
        get('category', 'x', 'a')
        get('brand', 'x', 'a')

        when:
        cache().invalidateAll()

        then:
        get('category', 'x', 'a').data.category == ['a#2']
        get('brand', 'x', 'a').data.brand == ['a#2']
    }

    void "a key is dropped in every partition of a partitioned loader"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)
        get('tenant', 'one', 'a', 'b')
        get('tenant', 'two', 'a')
        assert TENANT.get() == 2

        when:
        cache().invalidate('tenantLoader', 'a')

        then:
        get('tenant', 'one', 'a', 'b').data.tenant == ['a#3', 'b#1']
        get('tenant', 'two', 'a').data.tenant == ['a#4']
    }

    void "an unknown name fails and names the loaders that exist"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        cache().invalidate('nope', 'a')

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains("'nope'")
        e.message.contains('categoryLoader')
        e.message.contains('plainLoader')
    }

    void "a loader that is not shared fails and names the shared loaders"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        cache().invalidateAll('plainLoader')

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains("'plainLoader' is not shared")
        e.message.contains('categoryLoader')
        !e.message.contains('[plainLoader')
    }

    void "a null key in a collection fails, and an immutable collection of keys works"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)
        get('category', 'x', 'a')

        when:
        cache().invalidate('categoryLoader', List.of('a'))

        then: 'an immutable list is accepted'
        get('category', 'x', 'a').data.category == ['a#2']

        when:
        cache().invalidate('categoryLoader', ['a', null])

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains('null')
        get('category', 'x', 'a').data.category == ['a#2']
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('categoryLoader')
    static class CategoryLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            int batch = CATEGORY.incrementAndGet()
            CompletableFuture.completedFuture(keys.collectEntries { [(it): it + '#' + batch] } as Map<String, String>)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('brandLoader')
    static class BrandLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            int batch = BRAND.incrementAndGet()
            CompletableFuture.completedFuture(keys.collectEntries { [(it): it + '#' + batch] } as Map<String, String>)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('tenantLoader')
    static class TenantLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            int batch = TENANT.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { it + '#' + batch })
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('plainLoader')
    static class PlainLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            CompletableFuture.completedFuture(keys)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    static class VariablePartitioner implements GraphQLSharedCachePartitioner {
        @Override
        Object partition(GraphQLExecutionRequest request) {
            request.executionInput.variables.get('p')
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        CompletionStage<List<String>> category(String p, List<String> keys, @Named('categoryLoader') DataLoader<String, String> loader) {
            loader.loadMany(keys)
        }

        CompletionStage<List<String>> brand(String p, List<String> keys, @Named('brandLoader') DataLoader<String, String> loader) {
            loader.loadMany(keys)
        }

        CompletionStage<List<String>> tenant(String p, List<String> keys, @Named('tenantLoader') DataLoader<String, String> loader) {
            loader.loadMany(keys)
        }
    }

}
