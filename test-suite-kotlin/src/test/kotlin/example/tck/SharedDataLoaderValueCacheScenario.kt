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

import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader
import org.dataloader.ValueCache
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// The fixtures of the TCK scenario `shared-data-loader-value-cache`: a loader whose shared cache is an application `ValueCache`
// bean named after the loader, so that the executions share the values that the application cache holds.

@Singleton
@Requires(property = "tck.scenario", value = "shared-data-loader-value-cache")
class LabelLoader : MappedBatchLoader<String, String> {

    val batches = AtomicInteger()

    override fun load(codes: Set<String>): CompletionStage<Map<String, String>> {
        batches.incrementAndGet()
        return CompletableFuture.completedFuture(codes.associateWith { "label $it" })
    }
}

@Requires(property = "tck.scenario", value = "shared-data-loader-value-cache")
// tag::value-cache-store[]
@Singleton
@Named("labelLoader")
class LabelValueCache : ValueCache<String, String> {

    // an application cache needs a bound and an expiry, for example Caffeine; this map only grows
    private val values = ConcurrentHashMap<String, String>()

    override fun get(key: String): CompletableFuture<String> {
        val value = values[key]
        // a failed future is a miss
        return if (value == null) CompletableFuture.failedFuture(NoSuchElementException(key)) else CompletableFuture.completedFuture(value)
    }

    override fun set(key: String, value: String): CompletableFuture<String> {
        values[key] = value
        return CompletableFuture.completedFuture(value)
    }

    override fun delete(key: String): CompletableFuture<Void> {
        values.remove(key)
        return CompletableFuture.completedFuture<Void>(null)
    }

    override fun clear(): CompletableFuture<Void> {
        values.clear()
        return CompletableFuture.completedFuture<Void>(null)
    }
}
// end::value-cache-store[]

@Singleton
@GraphQLRootResolver
@Requires(property = "tck.scenario", value = "shared-data-loader-value-cache")
class SharedDataLoaderValueCacheQueries(private val labelLoader: LabelLoader, private val cache: LabelValueCache) {

    fun labelTitle(code: String, loader: DataLoader<String, String>): CompletionStage<String> = loader.load(code)

    fun labelBatches(): Int = labelLoader.batches.get()

    fun labelStored(code: String): Boolean = !cache.get(code).isCompletedExceptionally
}
