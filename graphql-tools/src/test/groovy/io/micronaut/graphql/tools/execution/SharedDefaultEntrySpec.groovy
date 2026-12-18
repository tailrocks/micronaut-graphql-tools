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
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.BatchLoaderEnvironment
import org.dataloader.BatchLoaderWithContext
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** The default entry of the shared batch loader caches: one entry, with a list of loader names, shares the cache of many loaders. */
class SharedDefaultEntrySpec extends AbstractSpec {

    static final String SPEC = 'SharedDefaultEntrySpec'
    static final String PREFIX = 'micronaut.graphql.tools.execution.shared-data-loaders.'

    /** The number of batch calls of each loader, by loader name. */
    static final Map<String, AtomicInteger> BATCHES = new ConcurrentHashMap<>()

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  subscription: Subscription
}

type Query {
  load(loader: String!, keys: [String!]!): [String]
}

type Subscription {
  items(events: Int!): Item!
}

type Item {
  title: String
}
"""

    static final Map DEFAULT_ENTRY = [
            (PREFIX + 'default.scope')    : 'global',
            (PREFIX + 'default.max-size') : 10,
            (PREFIX + 'default.applies-to'): ['product-*', 'category*'],
    ]

    void setup() {
        BATCHES.clear()
    }

    private static int batches(String loader) {
        BATCHES.computeIfAbsent(loader) { new AtomicInteger() }.get()
    }

    private ExecutionResult load(String loader, String... keys) {
        invoke('query($loader: String!, $keys: [String!]!) { load(loader: $loader, keys: $keys) }', [loader: loader, keys: keys.toList()])
    }

    void "the default entry shares the cache of every loader that matches a pattern, across executions"() {
        given:
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY)

        when:
        def first = load('productLoader', 'a', 'b')
        def second = load('productLoader', 'a', 'b')
        def other = load('productTypeLoader', 'a')
        def otherAgain = load('productTypeLoader', 'a')
        def category = load('categoryLoader', 'a')
        def categoryAgain = load('categoryLoader', 'a')

        then:
        first.errors.isEmpty()
        first.data.load == ['a#1', 'b#1']
        second.data.load == ['a#1', 'b#1']
        batches('productLoader') == 1
        other.data.load == ['a#1']
        otherAgain.data.load == ['a#1']
        batches('productTypeLoader') == 1
        category.data.load == ['a#1']
        categoryAgain.data.load == ['a#1']
        batches('categoryLoader') == 1
    }

    void "a loader that no pattern matches keeps the cache of each execution"() {
        given:
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY)

        when:
        def first = load('brandLoader', 'a')
        def second = load('brandLoader', 'a')

        then:
        first.data.load == ['a#1']
        second.data.load == ['a#2']
        batches('brandLoader') == 2
    }

    void "a catch-all pattern covers every loader that has no entry of its own"() {
        given:
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY + [(PREFIX + 'default.applies-to'): '*'])

        when:
        load('brandLoader', 'a')
        def second = load('brandLoader', 'a')

        then:
        second.data.load == ['a#1']
        batches('brandLoader') == 1
    }

    void "the default entry ignores the case and the separators of a pattern, and the list can be a comma separated text"() {
        given:
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY + [(PREFIX + 'default.applies-to'): 'PRODUCT_type-LOADER, brand*'])

        when:
        load('productTypeLoader', 'a')
        load('productTypeLoader', 'a')
        load('brandLoader', 'a')
        load('brandLoader', 'a')
        load('productLoader', 'a')
        load('productLoader', 'a')

        then:
        batches('productTypeLoader') == 1
        batches('brandLoader') == 1
        batches('productLoader') == 2
    }

    void "a loader with an entry of its own takes nothing from the default entry"() {
        given: 'the default entry keeps ten values, the entry of the category loader one'
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY + [(PREFIX + 'category-loader.scope')   : 'global',
                                                    (PREFIX + 'category-loader.max-size'): 1])

        when:
        load('categoryLoader', 'a', 'b')
        load('categoryLoader', 'a')
        load('productLoader', 'a', 'b')
        load('productLoader', 'a')

        then: 'the size of the named entry evicts a, and the size of the default entry does not'
        batches('categoryLoader') == 2
        batches('productLoader') == 1
    }

    void "an entry of its own that lacks a setting fails the startup, though the default entry has it"() {
        when:
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY + [(PREFIX + 'category-loader.scope'): 'global', 'micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-config] ')
        message.contains('shared-data-loaders.category-loader.max-size')
        !message.contains('applies-to')
    }

    void "a loader that is named default is covered by the default entry when applies-to lists it"() {
        given:
        startContext(SCHEMA, SPEC + '.named', [(PREFIX + 'default.scope')     : 'global',
                                               (PREFIX + 'default.max-size')  : 10,
                                               (PREFIX + 'default.applies-to'): ['default']])

        when:
        load('default', 'a')
        def second = load('default', 'a')

        then:
        second.data.load == ['a#1']
        batches('default') == 1
    }

    void "a default entry without applies-to fails the startup and names the key"() {
        when:
        startContext(SCHEMA, SPEC, [(PREFIX + 'default.scope')   : 'global',
                                    (PREFIX + 'default.max-size'): 10,
                                    'micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-config] ')
        message.contains(PREFIX + 'default.applies-to is not set')
    }

    void "a pattern of the default entry that matches no loader fails the startup and names the key and the pattern"() {
        when:
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY + [(PREFIX + 'default.applies-to'): ['product-*', 'nothing*'],
                                                    'micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[data-loader-not-found] ')
        message.contains(PREFIX + 'default.applies-to')
        message.contains("'nothing*'")
        !message.contains("'product-*'")
    }

    void "a loader that receives the context and is covered by the default entry fails the startup and names the loader and the key"() {
        when:
        startContext(SCHEMA, SPEC + '.ctx', DEFAULT_ENTRY + [(PREFIX + 'default.applies-to'): ['context*'],
                                                             'micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-context] ')
        message.contains("'contextLoader'")
        message.contains(PREFIX + 'default')
        message.contains('allow-context')
    }

    void "the default entry can allow the context, and then the loader that receives it is shared"() {
        given:
        startContext(SCHEMA, SPEC + '.ctx', DEFAULT_ENTRY + [(PREFIX + 'default.applies-to')  : ['context*'],
                                                             (PREFIX + 'default.allow-context'): true])

        when:
        load('contextLoader', 'a')
        def second = load('contextLoader', 'a')

        then:
        second.data.load == ['a#1']
        batches('contextLoader') == 1
    }

    void "the setting of the default entry is checked for each loader it covers, and the message names the loader"() {
        when:
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY + [(PREFIX + 'default.max-size'): 0, 'micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-config] ')
        message.contains(PREFIX + 'default.max-size is 0')
        message =~ /applies to the loader '(product|category)\w*Loader'/
    }

    void "a subscription does not use the shared cache of the default entry unless it says in-subscriptions"() {
        given:
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY)

        when:
        def events = subscribe(2)

        then:
        events.every { it.errors.isEmpty() }
        events*.data.items.title == ['k#1', 'k#2']
        batches('productLoader') == 2
    }

    void "in-subscriptions on the default entry lets a subscription and a query share the cache of a covered loader"() {
        given:
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY + [(PREFIX + 'default.in-subscriptions'): true])

        when:
        def events = subscribe(2)
        def query = load('productLoader', 'k')

        then:
        events.every { it.errors.isEmpty() }
        events*.data.items.title == ['k#1', 'k#1']
        query.data.load == ['k#1']
        batches('productLoader') == 1
    }

    void "applies-to on the entry of a loader fails the startup, names the key and says that only default has it"() {
        when:
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY + [(PREFIX + 'category-loader.scope')     : 'global',
                                                    (PREFIX + 'category-loader.max-size')  : 10,
                                                    (PREFIX + 'category-loader.applies-to'): ['category*'],
                                                    'micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-config] ')
        message.contains(PREFIX + 'category-loader.applies-to is set')
        message.contains('only the entry ' + PREFIX + 'default has an applies-to')
    }

    void "a pattern of applies-to that is empty fails the startup and names the key"() {
        when:
        startContext(SCHEMA, SPEC, DEFAULT_ENTRY + [(PREFIX + 'default.applies-to'): ['product-*', '-'],
                                                    'micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-config] ')
        message.contains(PREFIX + 'default.applies-to has an empty pattern')
    }

    void "a failure of the default entry for a loader offers one fix sentence with every way out"() {
        when:
        startContext(SCHEMA, SPEC + '.ctx', DEFAULT_ENTRY + [(PREFIX + 'default.applies-to'): ['context*'],
                                                             'micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.count('Fix: ') == 1
        message.contains('Fix: use a loader that does not take the context, or set ' + PREFIX + 'default.allow-context=true')
        message.contains(', or narrow ' + PREFIX + 'default.applies-to so that it leaves the loader out, or give the loader an entry of its own.')
    }

    private List<ExecutionResult> subscribe(int events) {
        def result = invoke("subscription { items(events: ${events}) { title } }".toString())
        Flux.from(result.<Publisher<ExecutionResult>> getData()).collectList().block()
    }

    /** The message of the failure that the startup raised: the cause that carries a code, not the wrapper that lists the failures. */
    private static String startupMessage(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.cause) {
            if (cause.message != null && (cause.message.startsWith('[shared-data-loader-') || cause.message.startsWith('[data-loader-not-found]'))) {
                return cause.message
            }
        }
        throw new AssertionError("No startup failure with a code in ${e}")
    }

    // ---- the beans

    private static CompletionStage<Map<String, String>> numbered(String loader, Set<String> keys) {
        int batch = BATCHES.computeIfAbsent(loader) { new AtomicInteger() }.incrementAndGet()
        CompletableFuture.completedFuture(keys.collectEntries { [(it): it + '#' + batch] } as Map<String, String>)
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    static class ProductLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            numbered('productLoader', keys)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    static class ProductTypeLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            int batch = BATCHES.computeIfAbsent('productTypeLoader') { new AtomicInteger() }.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { it + '#' + batch })
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    static class CategoryLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            numbered('categoryLoader', keys)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    static class BrandLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            numbered('brandLoader', keys)
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.ctx')
    @Singleton
    static class ContextLoader implements BatchLoaderWithContext<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys, BatchLoaderEnvironment environment) {
            int batch = BATCHES.computeIfAbsent('contextLoader') { new AtomicInteger() }.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { it + '#' + batch })
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.named')
    @Singleton
    @Named('default')
    static class DefaultNamedLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            numbered('default', keys)
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC + '(\\..*)?')
    @Singleton
    @GraphQLRootResolver
    static class Query {
        CompletionStage<List<String>> load(String loader, List<String> keys, DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader(loader).loadMany(keys)
        }

        Publisher<Item> items(int events) {
            Flux.range(0, events).map { new Item() }
        }
    }

    @GraphQLType
    static class Item {
    }

    @Requires(property = 'spec.name', pattern = SPEC + '(\\..*)?')
    @Singleton
    @GraphQLTypeResolver(Item)
    static class ItemResolver {
        CompletionStage<String> title(Item item, DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader('productLoader').load('k')
        }
    }

}
