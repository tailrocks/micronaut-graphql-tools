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

import graphql.GraphQLContext
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.execution.GraphQLContextContributor
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import io.micronaut.graphql.tools.execution.GraphQLSharedCachePartitioner
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

// The fixtures of the TCK scenario `shared-data-loader`: two batch loaders whose cache the executions share (see the
// `config.properties` of the scenario), counters of their batch calls and of the lookups of the shared cache, and switches
// that make the batch function of one of them wait for a release, or fail.

class HeldBatch(val future: CompletableFuture<Map<String, String>>, val keys: Set<String>)

@Singleton
@Requires(property = "tck.scenario", value = "shared-data-loader")
class SharedProbe : GraphQLSharedLoaderListener {
    val batches = AtomicInteger()
    val partBatches = AtomicInteger()
    val partSeen: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
    val seen: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
    val hold = AtomicBoolean()
    val failNext = AtomicBoolean()
    val held = ConcurrentLinkedQueue<HeldBatch>()
    val hits = AtomicInteger()
    val coalesced = AtomicInteger()
    val misses = AtomicInteger()
    val meeting = CountDownLatch(2)

    override fun lookup(loader: String, hits: Int, coalesced: Int, misses: Int) {
        if (loader == "sharedValueLoader") {
            this.hits.addAndGet(hits)
            this.coalesced.addAndGet(coalesced)
            this.misses.addAndGet(misses)
        }
    }
}

@Singleton
@Requires(property = "tck.scenario", value = "shared-data-loader")
class SharedLookingUpContributor : GraphQLContextContributor {

    override fun contribute(context: GraphQLContext, request: GraphQLExecutionRequest) {
        request.executionInput.dataLoaderRegistry.getDataLoader<String, String>("sharedValueLoader")
    }
}

@GraphQLType
class SharedEvent

@Singleton
@GraphQLTypeResolver(SharedEvent::class)
@Requires(property = "tck.scenario", value = "shared-data-loader")
class SharedEventFields {

    fun value(event: SharedEvent, environment: DataFetchingEnvironment): CompletionStage<String> =
        environment.getDataLoader<String, String>("sharedValueLoader")!!.load("k")
}

@GraphQLType
class SharedBox

@Singleton
@GraphQLTypeResolver(SharedBox::class)
@Requires(property = "tck.scenario", value = "shared-data-loader")
class SharedBoxFields(private val probe: SharedProbe) {

    fun met(box: SharedBox): Boolean {
        probe.meeting.countDown()
        return probe.meeting.await(3, TimeUnit.SECONDS)
    }
}

private fun sharedValues(keys: Set<String>): Map<String, String> = keys.associateWith { "v:$it" }

@Singleton
@Requires(property = "tck.scenario", value = "shared-data-loader")
class SharedValueLoader(private val probe: SharedProbe) : MappedBatchLoader<String, String> {

    override fun load(keys: Set<String>): CompletionStage<Map<String, String>> {
        probe.batches.incrementAndGet()
        probe.seen.addAll(keys)
        if (probe.failNext.getAndSet(false)) {
            return CompletableFuture.failedFuture(IllegalStateException("the batch function failed"))
        }
        if (probe.hold.get()) {
            val future = CompletableFuture<Map<String, String>>()
            probe.held.add(HeldBatch(future, keys))
            return future
        }
        return CompletableFuture.completedFuture(sharedValues(keys))
    }
}

@Singleton
@Requires(property = "tck.scenario", value = "shared-data-loader")
class SharedPartLoader(private val probe: SharedProbe) : MappedBatchLoader<String, String> {

    override fun load(keys: Set<String>): CompletionStage<Map<String, String>> {
        probe.partBatches.incrementAndGet()
        probe.partSeen.addAll(keys)
        return CompletableFuture.completedFuture(sharedValues(keys))
    }
}

// Names the partition from the operation variable `p`; a real application derives it from the authenticated principal.
@Singleton
@Requires(property = "tck.scenario", value = "shared-data-loader")
class SharedVariablePartitioner : GraphQLSharedCachePartitioner {

    override fun partition(request: GraphQLExecutionRequest): Any = request.executionInput.variables["p"]!!
}

@Singleton
@GraphQLRootResolver
@Requires(property = "tck.scenario", value = "shared-data-loader")
class SharedDataLoaderQueries(private val probe: SharedProbe) {

    fun sharedGet(keys: List<String>, @Named("sharedValueLoader") loader: DataLoader<String, String>): CompletionStage<List<String>> =
        loader.loadMany(keys)

    fun sharedPartGet(partition: String?, keys: List<String>, @Named("sharedPartLoader") loader: DataLoader<String, String>): CompletionStage<List<String>> =
        loader.loadMany(keys)

    fun sharedPartBatches(): Int = probe.partBatches.get()

    fun sharedPartSeen(): List<String> = synchronized(probe.partSeen) { ArrayList(probe.partSeen) }

    fun sharedBatches(): Int = probe.batches.get()

    fun sharedSeen(): List<String> = synchronized(probe.seen) { ArrayList(probe.seen) }

    fun sharedPending(): Int = probe.held.size

    fun sharedHold(on: Boolean): Boolean {
        probe.hold.set(on)
        return on
    }

    fun sharedFailNext(): Boolean {
        probe.failNext.set(true)
        return true
    }

    fun sharedRelease(fail: Boolean): Int {
        var released = 0
        while (true) {
            val next = probe.held.poll() ?: break
            if (fail) {
                next.future.completeExceptionally(IllegalStateException("the batch function failed"))
            } else {
                next.future.complete(sharedValues(next.keys))
            }
            released++
        }
        return released
    }

    fun sharedHits(): Int = probe.hits.get()

    fun sharedCoalesced(): Int = probe.coalesced.get()

    fun sharedMisses(): Int = probe.misses.get()

    fun sharedEvents(count: Int): Publisher<SharedEvent> = Flux.range(0, count).map { SharedEvent() }
    fun sharedBox(key: String, @Named("sharedValueLoader") loader: DataLoader<String, String>): CompletionStage<SharedBox> =
        loader.load(key).thenApply { SharedBox() }
}
