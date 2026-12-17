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
package example.tck

import groovy.transform.CompileStatic
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.execution.GraphQLDataLoaderOptionsCustomizer
import jakarta.inject.Singleton
import org.dataloader.DataLoader
import org.dataloader.DataLoaderOptions
import org.dataloader.MappedBatchLoader
import org.dataloader.ValueCache

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// The fixtures of the TCK scenario `data-loader-value-cache`: an application cache, a `ValueCache` bean, that a customizer
// gives to one loader, so that the executions share its values, and a counter that shows how often the loader ran.

@CompileStatic
@Singleton
@Requires(property = 'tck.scenario', value = 'data-loader-value-cache')
class SkuLoader implements MappedBatchLoader<String, String> {

    final AtomicInteger batches = new AtomicInteger()

    @Override
    CompletionStage<Map<String, String>> load(Set<String> skus) {
        batches.incrementAndGet()
        Map<String, String> titles = [:]
        skus.each { String sku -> titles.put(sku, "title of $sku".toString()) }
        return CompletableFuture.completedFuture(titles)
    }
}

@Requires(property = 'tck.scenario', value = 'data-loader-value-cache')
// tag::value-cache[]
@CompileStatic
@Singleton
class SkuValueCache implements ValueCache<String, String> {

    // an application cache needs a bound and an expiry, for example Caffeine; this map only grows
    private final Map<String, String> values = new ConcurrentHashMap<>()

    @Override
    CompletableFuture<String> get(String key) {
        String value = values.get(key)
        // a failed future is a miss
        return value == null ? CompletableFuture.<String> failedFuture(new NoSuchElementException(key)) : CompletableFuture.completedFuture(value)
    }

    @Override
    CompletableFuture<String> set(String key, String value) {
        values.put(key, value)
        return CompletableFuture.completedFuture(value)
    }

    @Override
    CompletableFuture<Void> delete(String key) {
        values.remove(key)
        return CompletableFuture.<Void> completedFuture(null)
    }

    @Override
    CompletableFuture<Void> clear() {
        values.clear()
        return CompletableFuture.<Void> completedFuture(null)
    }
}
// end::value-cache[]

@Requires(property = 'tck.scenario', value = 'data-loader-value-cache')
// tag::customizer[]
@CompileStatic
@Singleton
class SkuLoaderOptions implements GraphQLDataLoaderOptionsCustomizer {

    private final SkuValueCache cache

    SkuLoaderOptions(SkuValueCache cache) {
        this.cache = cache
    }

    @Override
    String getLoaderName() {
        return 'skuLoader'
    }

    @Override
    DataLoaderOptions customize(DataLoaderOptions options) {
        if (!options.cachingEnabled()) {
            // a subscription event has no cache by design: keep that
            return options
        }
        // valueCache() exists in java-dataloader 3.x and 6.x, so one body serves both
        return new DataLoaderOptions() {
            @Override
            Optional<ValueCache<?, ?>> valueCache() {
                return Optional.<ValueCache<?, ?>> of(cache)
            }
        }
    }
}
// end::customizer[]

@CompileStatic
@Singleton
@GraphQLRootResolver
@Requires(property = 'tck.scenario', value = 'data-loader-value-cache')
class DataLoaderValueCacheQueries {

    private final SkuLoader skuLoader

    DataLoaderValueCacheQueries(SkuLoader skuLoader) {
        this.skuLoader = skuLoader
    }

    CompletionStage<String> skuTitle(String sku, DataLoader<String, String> loader) {
        return loader.load(sku)
    }

    int skuBatches() {
        return skuLoader.batches.get()
    }
}
