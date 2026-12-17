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

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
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
import org.dataloader.DataLoaderFactory
import org.dataloader.DataLoaderOptions
import org.dataloader.MappedBatchLoader
import org.dataloader.Try
import org.dataloader.ValueCache
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import org.slf4j.LoggerFactory
import reactor.core.publisher.Flux
import spock.util.concurrent.PollingConditions

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * A shared loader whose store is an application {@code ValueCache}: the executions share what the application cache holds,
 * the application cache sees every set and delete, and the invalidation of the library reaches it.
 */
class SharedValueCacheSpec extends AbstractSpec {

    static final String SPEC = 'SharedValueCacheSpec'
    static final String PREFIX = 'micronaut.graphql.tools.execution.shared-data-loaders.'
    static final String SHARED_LOADERS_LOGGER = 'io.micronaut.graphql.tools.internal.execution.shared.SharedLoaders'

    /** The number of batch calls of each loader, by loader name. */
    static final Map<String, AtomicInteger> BATCHES = new ConcurrentHashMap<>()
    /** The calls of a mapping function that the registry must not make. */
    static final AtomicInteger COMPUTE_CALLS = new AtomicInteger()
    /** The listener of the shared caches: how many calls joined a load. */
    static final AtomicInteger COALESCED = new AtomicInteger()
    /** The batch function of {@code gatedLoader} completes when this does. */
    static volatile CompletableFuture<Void> GATE = new CompletableFuture<>()

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  subscription: Subscription
}

type Query {
  load(loader: String!, keys: [String!]!): [String]
  viaCompute(key: String!): String
}

type Subscription {
  items(events: Int!): Item!
}

type Item {
  title: String
}
"""

    ListAppender<ILoggingEvent> warnings

    void setup() {
        BATCHES.clear()
        COMPUTE_CALLS.set(0)
        COALESCED.set(0)
        GATE = new CompletableFuture<>()
    }

    void cleanup() {
        if (warnings != null) {
            ((Logger) LoggerFactory.getLogger(SHARED_LOADERS_LOGGER)).detachAppender(warnings)
        }
    }

    private static int batches(String loader) {
        BATCHES.computeIfAbsent(loader) { new AtomicInteger() }.get()
    }

    private static Map entry(String loader, Map more = [:]) {
        ([(PREFIX + loader + '.scope'): 'global', (PREFIX + loader + '.value-cache'): true] + more.collectEntries { k, v -> [(PREFIX + loader + '.' + k): v] }) as Map
    }

    private ExecutionResult load(String loader, String... keys) {
        invoke('query($loader: String!, $keys: [String!]!) { load(loader: $loader, keys: $keys) }', [loader: loader, keys: keys.toList()])
    }

    private CompletableFuture<ExecutionResult> loadAsync(String loader, String... keys) {
        invokeAsync('query($loader: String!, $keys: [String!]!) { load(loader: $loader, keys: $keys) }', [loader: loader, keys: keys.toList()])
                .toFuture()
    }

    private GraphQLSharedLoaderCache invalidation() {
        applicationContext.getBean(GraphQLSharedLoaderCache)
    }

    private <T> T cache(Class<T> type) {
        applicationContext.getBean(type)
    }

    private static void eventually(Closure assertions) {
        new PollingConditions(timeout: 10).eventually(assertions)
    }

    void "two executions share one batch, and the values live in the application cache"() {
        given:
        startContext(SCHEMA, SPEC, entry('product-loader'))

        when:
        def first = load('productLoader', 'a', 'b')
        def second = load('productLoader', 'b', 'a')

        then:
        first.errors.isEmpty()
        first.data.load == ['a#1', 'b#1']
        second.data.load == ['b#1', 'a#1']
        batches('productLoader') == 1
        cache(ProductCache).values == [a: 'a#1', b: 'b#1']
        cache(ProductCache).sets == [[a: 'a#1', b: 'b#1']]
    }

    void "a value that the application cache already holds is used and never loaded"() {
        given:
        startContext(SCHEMA, SPEC, entry('product-loader'))
        cache(ProductCache).values['a'] = 'from the cache'

        when:
        def result = load('productLoader', 'a', 'b')

        then:
        result.data.load == ['from the cache', 'b#1']
        cache(ProductCache).sets == [[b: 'b#1']]
    }

    void "a loader without value-cache keeps the library's cache, and the application cache stays unused"() {
        given:
        startContext(SCHEMA, SPEC, [(PREFIX + 'product-loader.scope'): 'global', (PREFIX + 'product-loader.max-size'): 10])

        when:
        load('productLoader', 'a')
        def second = load('productLoader', 'a')

        then:
        second.data.load == ['a#1']
        batches('productLoader') == 1
        cache(ProductCache).sets.isEmpty()
        cache(ProductCache).lookups.get() == 0
    }

    void "concurrent cold executions join one load"() {
        given:
        startContext(SCHEMA, SPEC, entry('gated-loader'))

        when:
        def first = loadAsync('gatedLoader', 'a')
        eventually { assert batches('gatedLoader') == 1 }
        def second = loadAsync('gatedLoader', 'a')
        eventually { assert COALESCED.get() == 1 }
        GATE.complete(null)

        then:
        first.get(10, java.util.concurrent.TimeUnit.SECONDS).data.load == ['a#gated']
        second.get(10, java.util.concurrent.TimeUnit.SECONDS).data.load == ['a#gated']
        batches('gatedLoader') == 1
        cache(GatedCache).sets == [[a: 'a#gated']]
    }

    void "invalidating a key reaches the application cache, and the next execution loads again"() {
        given:
        startContext(SCHEMA, SPEC, entry('product-loader'))
        load('productLoader', 'a', 'b')

        when:
        invalidation().invalidate('productLoader', 'a')
        def result = load('productLoader', 'a', 'b')

        then:
        cache(ProductCache).deletes == ['a']
        result.data.load == ['a#2', 'b#1']
        batches('productLoader') == 2
    }

    void "invalidating several keys deletes each of them"() {
        given:
        startContext(SCHEMA, SPEC, entry('product-loader'))
        load('productLoader', 'a', 'b', 'c')

        when:
        invalidation().invalidate('productLoader', ['a', 'c'])

        then:
        cache(ProductCache).deletes.sort() == ['a', 'c']
        cache(ProductCache).values == [b: 'b#1']
    }

    void "invalidating a loader clears the application cache of that loader only, and invalidating all clears every one"() {
        given:
        startContext(SCHEMA, SPEC, entry('product-loader') + entry('category-loader'))
        load('productLoader', 'a')
        load('categoryLoader', 'a')

        when:
        invalidation().invalidateAll('productLoader')

        then:
        cache(ProductCache).clears.get() == 1
        cache(CategoryCache).clears.get() == 0
        cache(CategoryCache).values == [a: 'a#1']

        when:
        invalidation().invalidateAll()

        then:
        cache(ProductCache).clears.get() == 2
        cache(CategoryCache).clears.get() == 1
        cache(CategoryCache).values.isEmpty()
    }

    void "invalidating a key while its load is in progress leaves nothing of that load cached"() {
        given:
        startContext(SCHEMA, SPEC, entry('gated-loader'))
        def running = loadAsync('gatedLoader', 'a')
        eventually { assert batches('gatedLoader') == 1 }

        when:
        invalidation().invalidate('gatedLoader', 'a')
        GATE.complete(null)

        then: 'the execution that waited gets its value, and the application cache never saw a set'
        running.get(10, java.util.concurrent.TimeUnit.SECONDS).data.load == ['a#gated']
        cache(GatedCache).sets.isEmpty()
        cache(GatedCache).values.isEmpty()

        when:
        def later = load('gatedLoader', 'a')

        then:
        later.data.load == ['a#gated']
        batches('gatedLoader') == 2
    }

    void "a failure, a missing key and a null value are never given to the application cache"() {
        given:
        startContext(SCHEMA, SPEC, entry('flaky-loader'))

        when:
        def mixed = load('flakyLoader', 'ok', 'gone', 'nil')
        def failed = load('flakyLoader', 'bad')

        then:
        mixed.data.load == ['ok#1', null, null]
        failed.errors.size() == 1
        cache(FlakyCache).sets == [[ok: 'ok#1']]
        cache(FlakyCache).values == [ok: 'ok#1']
    }

    void "a lookup that fails or is not supported is a miss, and the load still answers"() {
        given:
        startContext(SCHEMA, SPEC, entry('product-loader'))
        cache(ProductCache).mode = mode

        when:
        def first = load('productLoader', 'a')
        def second = load('productLoader', 'a')

        then:
        first.errors.isEmpty()
        first.data.load == ['a#1']
        second.data.load == ['a#2']
        batches('productLoader') == 2

        where:
        mode << ['get-fails', 'not-supported']
    }

    void "a store that fails does not fail the load"() {
        given:
        startContext(SCHEMA, SPEC, entry('product-loader'))
        cache(ProductCache).mode = mode

        when:
        def first = load('productLoader', 'a')
        def second = load('productLoader', 'a')

        then:
        first.errors.isEmpty()
        first.data.load == ['a#1']
        second.data.load == ['a#2']
        cache(ProductCache).values.isEmpty()

        where:
        mode << ['set-fails', 'not-supported']
    }

    void "the default entry gives each loader it covers the cache bean of that loader"() {
        given:
        startContext(SCHEMA, SPEC, [(PREFIX + 'default.scope')     : 'global',
                                    (PREFIX + 'default.value-cache'): true,
                                    (PREFIX + 'default.applies-to') : ['product-loader', 'category-loader']])

        when:
        load('productLoader', 'a')
        load('productLoader', 'a')
        load('categoryLoader', 'x')
        load('categoryLoader', 'x')

        then:
        batches('productLoader') == 1
        batches('categoryLoader') == 1
        cache(ProductCache).values == [a: 'a#1']
        cache(CategoryCache).values == [x: 'x#1']
    }

    void "a loader that receives the context is stored in the application cache once the entry allows the context"() {
        given:
        startContext(SCHEMA, SPEC, entry('context-loader', ['allow-context': true]))

        when:
        load('contextLoader', 'a')
        def second = load('contextLoader', 'a')

        then:
        second.data.load == ['a#1']
        batches('contextLoader') == 1
        cache(ContextCache).values == [a: 'a#1']
    }

    void "a loader that receives the context fails the startup without allow-context, though the entry has a value cache"() {
        when:
        startContext(SCHEMA, SPEC, entry('context-loader') + ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-context] ')
        message.contains("'contextLoader'")
    }

    void "a subscription does not use the application cache unless the entry says in-subscriptions"() {
        given:
        startContext(SCHEMA, SPEC, entry('product-loader'))

        when:
        def events = subscribe(2)

        then:
        events*.data.items.title == ['k#1', 'k#2']
        cache(ProductCache).sets.isEmpty()
    }

    void "in-subscriptions lets the events and a query share the application cache"() {
        given:
        startContext(SCHEMA, SPEC, entry('product-loader', ['in-subscriptions': true]))

        when:
        def events = subscribe(2)
        def query = load('productLoader', 'k')

        then:
        events*.data.items.title == ['k#1', 'k#1']
        query.data.load == ['k#1']
        batches('productLoader') == 1
        cache(ProductCache).values == [k: 'k#1']
    }

    void "computeIfAbsent with the name of a shared loader bean returns the shared loader and does not call the mapping function"() {
        given:
        startContext(SCHEMA, SPEC, entry('product-loader'))

        when:
        def first = invoke('{ viaCompute(key: "a") }')
        def second = invoke('{ viaCompute(key: "a") }')

        then:
        first.errors.isEmpty()
        first.data.viaCompute == 'a#1'
        second.data.viaCompute == 'a#1'
        COMPUTE_CALLS.get() == 0
        batches('productLoader') == 1
        cache(ProductCache).values == [a: 'a#1']
    }

    void "a missing ValueCache bean fails the startup and names the entry, the loader and the qualifier"() {
        when:
        startContext(SCHEMA, SPEC + '.nocache', entry('product-loader') + ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-config] ')
        message.contains(PREFIX + 'product-loader.value-cache')
        message.contains("'productLoader'")
        message.contains('@Named("productLoader")')
        message.contains('org.dataloader.ValueCache')
    }

    void "a missing ValueCache bean of a loader that the default entry covers names the loader and the default entry"() {
        when:
        startContext(SCHEMA, SPEC + '.nocache', [(PREFIX + 'default.scope')     : 'global',
                                                 (PREFIX + 'default.value-cache'): true,
                                                 (PREFIX + 'default.applies-to') : ['product-loader'],
                                                 'micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-config] ')
        message.contains(PREFIX + 'default.value-cache')
        message.contains('@Named("productLoader")')
        message.contains('applies to the loader \'productLoader\'')
        message.count('Fix: ') == 1
    }

    void "#setting on an entry with value-cache fails the startup and names the key"() {
        when:
        startContext(SCHEMA, SPEC, entry('product-loader', more) + ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-config] ')
        message.contains(PREFIX + 'product-loader.' + setting)

        where:
        setting       | more
        'max-size'    | ['max-size': 10]
        'time-to-live'| ['time-to-live': '5m']
        'scope'       | ['scope': 'partitioned']
    }

    void "a customizer that sets a ValueCache on an entry with value-cache fails the startup"() {
        when:
        startContext(SCHEMA, SPEC + '.customizer', entry('product-loader') + ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-options] ')
        message.contains("'productLoader'")
        message.contains(PREFIX + 'product-loader.value-cache')
    }

    void "a customizer that sets a ValueCache on another shared loader logs one warning that names the loader, and the startup succeeds"() {
        given:
        warnings = new ListAppender<ILoggingEvent>()
        warnings.start()
        ((Logger) LoggerFactory.getLogger(SHARED_LOADERS_LOGGER)).addAppender(warnings)

        when:
        startContext(SCHEMA, SPEC + '.customizer', [(PREFIX + 'product-loader.scope'): 'global', (PREFIX + 'product-loader.max-size'): 10,
                                                    'micronaut.graphql.tools.eager-init': true])
        def result = load('productLoader', 'a')

        then:
        result.errors.isEmpty()
        def found = warnings.list.findAll { it.level == Level.WARN && it.formattedMessage.contains("'productLoader'") }
        found.size() == 1
        found[0].formattedMessage.contains('value-cache=true')
    }

    void "a cache bean that injects a Provider of GraphQLSharedLoaderCache starts, and can invalidate through it"() {
        given:
        startContext(SCHEMA, SPEC + '.provider', entry('product-loader'))
        load('productLoader', 'a')

        when:
        cache(ProviderCache).invalidateThroughTheLibrary('a')

        then:
        cache(ProviderCache).deletes == ['a']
        load('productLoader', 'a').data.load == ['a#2']
    }

    void "a cache bean that injects GraphQLSharedLoaderCache itself is a cycle that fails the startup, which the guide says to break with a Provider"() {
        when:
        startContext(SCHEMA, SPEC + '.cycle', entry('product-loader') + ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        causes(e).any { it instanceof io.micronaut.context.exceptions.BeanInstantiationException }
        // where the stack runs out decides whether the JVM reports it as the overflow or as a failed bootstrap of a lambda
        causes(e).any { it instanceof StackOverflowError || it instanceof BootstrapMethodError }
    }

    void "the cache bean is found by the qualifier of Micronaut: without regard to case, and by the simple class name when it has no @Named"() {
        given:
        startContext(SCHEMA, SPEC + '.qualifier', entry('product-loader') + entry('brand-loader'))

        when:
        load('productLoader', 'a')
        load('productLoader', 'a')
        load('brandLoader', 'b')
        load('brandLoader', 'b')

        then: '@Named("PRODUCTloader") serves productLoader, and the class BrandLoader serves brandLoader'
        batches('productLoader') == 1
        batches('brandLoader') == 1
        cache(UpperCaseCache).values == [a: 'a#1']
        cache(QualifierBeans.BrandLoader).values == [b: 'b#1']
    }

    private List<ExecutionResult> subscribe(int events) {
        def result = invoke("subscription { items(events: ${events}) { title } }".toString())
        Flux.from(result.<Publisher<ExecutionResult>> getData()).collectList().block()
    }

    private static List<Throwable> causes(Throwable e) {
        List<Throwable> chain = []
        for (Throwable cause = e; cause != null && !chain.contains(cause); cause = cause.cause) {
            chain << cause
        }
        chain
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

    private static int count(String loader) {
        BATCHES.computeIfAbsent(loader) { new AtomicInteger() }.incrementAndGet()
    }

    @Requires(property = 'spec.name', pattern = SPEC + '(\\..*)?')
    @Singleton
    static class ProductLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            int batch = count('productLoader')
            CompletableFuture.completedFuture(keys.collectEntries { [(it): it + '#' + batch] } as Map<String, String>)
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC + '(\\..*)?')
    @Singleton
    static class CategoryLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            int batch = count('categoryLoader')
            CompletableFuture.completedFuture(keys.collect { it + '#' + batch })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC + '(\\..*)?')
    @Singleton
    static class ContextLoader implements BatchLoaderWithContext<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys, BatchLoaderEnvironment environment) {
            int batch = count('contextLoader')
            CompletableFuture.completedFuture(keys.collect { it + '#' + batch })
        }
    }

    /** Answers when {@code GATE} completes, so that a test can hold a load open. */
    @Requires(property = 'spec.name', pattern = SPEC + '(\\..*)?')
    @Singleton
    static class GatedLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            count('gatedLoader')
            GATE.thenApply { keys.collectEntries { [(it): it + '#gated'] } as Map<String, String> }
        }
    }

    /** Fails for the key {@code bad}, leaves out {@code gone}, answers {@code null} for {@code nil}. */
    @Requires(property = 'spec.name', pattern = SPEC + '(\\..*)?')
    @Singleton
    static class FlakyLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            int batch = count('flakyLoader')
            if (keys.contains('bad')) {
                return CompletableFuture.<Map<String, String>> failedFuture(new IllegalStateException('bad key'))
            }
            Map<String, String> loaded = [:]
            keys.each { String key ->
                if (key == 'nil') {
                    loaded.put(key, null)
                } else if (key != 'gone') {
                    loaded.put(key, key + '#' + batch)
                }
            }
            CompletableFuture.completedFuture(loaded)
        }
    }

    /** An application cache that records what it is asked, and can be made to fail. */
    abstract static class RecordingCache implements ValueCache<String, String> {
        final Map<String, String> values = new ConcurrentHashMap<>()
        final List<Map<String, String>> sets = Collections.synchronizedList([])
        final List<String> deletes = Collections.synchronizedList([])
        final AtomicInteger clears = new AtomicInteger()
        final AtomicInteger lookups = new AtomicInteger()
        volatile String mode = 'ok'

        @Override
        CompletableFuture<String> get(String key) {
            values[key] == null ? CompletableFuture.<String> failedFuture(new NoSuchElementException(key)) : CompletableFuture.completedFuture(values[key])
        }

        @Override
        CompletableFuture<List<Try<String>>> getValues(List<String> keys) {
            lookups.incrementAndGet()
            if (mode == 'not-supported') {
                throw new ValueCache.ValueCachingNotSupported()
            }
            if (mode == 'get-fails') {
                return CompletableFuture.<List<Try<String>>> failedFuture(new IllegalStateException('cache down'))
            }
            CompletableFuture.completedFuture(keys.collect { String key ->
                values[key] == null ? Try.<String> failed(new NoSuchElementException(key)) : Try.succeeded(values[key])
            })
        }

        @Override
        CompletableFuture<String> set(String key, String value) {
            values[key] = value
            CompletableFuture.completedFuture(value)
        }

        @Override
        CompletableFuture<List<String>> setValues(List<String> keys, List<String> newValues) {
            if (mode == 'not-supported') {
                throw new ValueCache.ValueCachingNotSupported()
            }
            if (mode == 'set-fails') {
                return CompletableFuture.<List<String>> failedFuture(new IllegalStateException('cache down'))
            }
            Map<String, String> batch = [:]
            keys.eachWithIndex { String key, int i -> batch[key] = newValues[i] }
            sets << batch
            values.putAll(batch)
            CompletableFuture.completedFuture(newValues)
        }

        @Override
        CompletableFuture<Void> delete(String key) {
            deletes << key
            values.remove(key)
            CompletableFuture.<Void> completedFuture(null)
        }

        @Override
        CompletableFuture<Void> clear() {
            clears.incrementAndGet()
            values.clear()
            CompletableFuture.<Void> completedFuture(null)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('productLoader')
    static class ProductCache extends RecordingCache {
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('categoryLoader')
    static class CategoryCache extends RecordingCache {
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('contextLoader')
    static class ContextCache extends RecordingCache {
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('gatedLoader')
    static class GatedCache extends RecordingCache {
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('flakyLoader')
    static class FlakyCache extends RecordingCache {
    }

    @Requires(property = 'spec.name', value = SPEC + '.qualifier')
    @Singleton
    @Named('PRODUCTloader')
    static class UpperCaseCache extends RecordingCache {
    }

    /** Holds a cache bean that has no qualifier, so that Micronaut names it after its simple class name. */
    static class QualifierBeans {
        @Requires(property = 'spec.name', value = SPEC + '.qualifier')
        @Singleton
        static class BrandLoader extends RecordingCache {
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC + '(\\..*)?')
    @Singleton
    static class BrandLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            int batch = count('brandLoader')
            CompletableFuture.completedFuture(keys.collectEntries { [(it): it + '#' + batch] } as Map<String, String>)
        }
    }

    /** A cache that reaches the library's invalidation through a {@code Provider}, which does not make a cycle. */
    @Requires(property = 'spec.name', value = SPEC + '.provider')
    @Singleton
    @Named('productLoader')
    static class ProviderCache extends RecordingCache {
        private final jakarta.inject.Provider<GraphQLSharedLoaderCache> library

        ProviderCache(jakarta.inject.Provider<GraphQLSharedLoaderCache> library) {
            this.library = library
        }

        void invalidateThroughTheLibrary(String key) {
            library.get().invalidate('productLoader', key)
        }
    }

    /** A cache that injects the library's invalidation directly, which is a cycle. */
    @Requires(property = 'spec.name', value = SPEC + '.cycle')
    @Singleton
    @Named('productLoader')
    static class CycleCache extends RecordingCache {
        CycleCache(GraphQLSharedLoaderCache library) {
        }
    }

    /** Gives {@code productLoader} an own ValueCache through its options. */
    @Requires(property = 'spec.name', value = SPEC + '.customizer')
    @Singleton
    static class ProductOptions implements GraphQLDataLoaderOptionsCustomizer {
        @Override
        String getLoaderName() {
            'productLoader'
        }

        @Override
        DataLoaderOptions customize(DataLoaderOptions options) {
            new DataLoaderOptions() {
                @Override
                Optional<ValueCache<?, ?>> valueCache() {
                    Optional.<ValueCache<?, ?>> of(new ProductCache())
                }
            }
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    static class Listener implements GraphQLSharedLoaderListener {
        @Override
        void lookup(String loader, int hits, int coalesced, int misses) {
            COALESCED.addAndGet(coalesced)
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC + '(\\..*)?')
    @Singleton
    @GraphQLRootResolver
    static class Query {
        CompletionStage<List<String>> load(String loader, List<String> keys, DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader(loader).loadMany(keys)
        }

        CompletionStage<String> viaCompute(String key, DataFetchingEnvironment environment) {
            DataLoader<String, String> loader = environment.getDataLoaderRegistry().<String, String> computeIfAbsent('productLoader') {
                COMPUTE_CALLS.incrementAndGet()
                DataLoaderFactory.newDataLoader({ keys -> CompletableFuture.completedFuture(keys) } as BatchLoader<String, String>)
            }
            loader.load(key)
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
