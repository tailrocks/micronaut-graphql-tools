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
import groovy.transform.CompileStatic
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

@CompileStatic
class HeldBatch {
    final CompletableFuture<Map<String, String>> future
    final Set<String> keys

    HeldBatch(CompletableFuture<Map<String, String>> future, Set<String> keys) {
        this.future = future
        this.keys = keys
    }
}

@CompileStatic
@Singleton
@Requires(property = 'tck.scenario', value = 'shared-data-loader')
class SharedProbe implements GraphQLSharedLoaderListener {
    final AtomicInteger batches = new AtomicInteger()
    final AtomicInteger partBatches = new AtomicInteger()
    final List<String> partSeen = Collections.synchronizedList(new ArrayList<String>())
    final List<String> seen = Collections.synchronizedList(new ArrayList<String>())
    final AtomicBoolean hold = new AtomicBoolean()
    final AtomicBoolean failNext = new AtomicBoolean()
    final ConcurrentLinkedQueue<HeldBatch> held = new ConcurrentLinkedQueue<>()
    final AtomicInteger hits = new AtomicInteger()
    final AtomicInteger coalesced = new AtomicInteger()
    final AtomicInteger misses = new AtomicInteger()
    final CountDownLatch meeting = new CountDownLatch(2)

    @Override
    void lookup(String loader, int hitCount, int coalescedCount, int missCount) {
        if (loader == 'sharedValueLoader') {
            hits.addAndGet(hitCount)
            coalesced.addAndGet(coalescedCount)
            misses.addAndGet(missCount)
        }
    }

    static Map<String, String> values(Set<String> keys) {
        Map<String, String> values = new LinkedHashMap<>()
        for (String key : keys) {
            values.put(key, 'v:' + key)
        }
        return values
    }
}

@CompileStatic
@Singleton
@Requires(property = 'tck.scenario', value = 'shared-data-loader')
class SharedValueLoader implements MappedBatchLoader<String, String> {

    private final SharedProbe probe

    SharedValueLoader(SharedProbe probe) {
        this.probe = probe
    }

    @Override
    CompletionStage<Map<String, String>> load(Set<String> keys) {
        probe.batches.incrementAndGet()
        probe.seen.addAll(keys)
        if (probe.failNext.getAndSet(false)) {
            return CompletableFuture.<Map<String, String>> failedFuture(new IllegalStateException('the batch function failed'))
        }
        if (probe.hold.get()) {
            CompletableFuture<Map<String, String>> future = new CompletableFuture<>()
            probe.held.add(new HeldBatch(future, keys))
            return future
        }
        return CompletableFuture.completedFuture(SharedProbe.values(keys))
    }
}

@CompileStatic
@Singleton
@Requires(property = 'tck.scenario', value = 'shared-data-loader')
class SharedPartLoader implements MappedBatchLoader<String, String> {

    private final SharedProbe probe

    SharedPartLoader(SharedProbe probe) {
        this.probe = probe
    }

    @Override
    CompletionStage<Map<String, String>> load(Set<String> keys) {
        probe.partBatches.incrementAndGet()
        probe.partSeen.addAll(keys)
        return CompletableFuture.completedFuture(SharedProbe.values(keys))
    }
}

// Names the partition from the operation variable `p`; a real application derives it from the authenticated principal.
@CompileStatic
@Singleton
@Requires(property = 'tck.scenario', value = 'shared-data-loader')
class SharedVariablePartitioner implements GraphQLSharedCachePartitioner {

    @Override
    Object partition(GraphQLExecutionRequest request) {
        return request.executionInput.variables.get('p')
    }
}

@CompileStatic
@Singleton
@GraphQLRootResolver
@Requires(property = 'tck.scenario', value = 'shared-data-loader')
class SharedDataLoaderQueries {

    private final SharedProbe probe

    SharedDataLoaderQueries(SharedProbe probe) {
        this.probe = probe
    }

    CompletionStage<List<String>> sharedGet(List<String> keys, @Named('sharedValueLoader') DataLoader<String, String> loader) {
        return loader.loadMany(keys)
    }

    CompletionStage<List<String>> sharedPartGet(String partition, List<String> keys, @Named('sharedPartLoader') DataLoader<String, String> loader) {
        return loader.loadMany(keys)
    }

    int sharedPartBatches() {
        return probe.partBatches.get()
    }

    List<String> sharedPartSeen() {
        synchronized (probe.partSeen) {
            return new ArrayList<String>(probe.partSeen)
        }
    }

    int sharedBatches() {
        return probe.batches.get()
    }

    List<String> sharedSeen() {
        synchronized (probe.seen) {
            return new ArrayList<String>(probe.seen)
        }
    }

    int sharedPending() {
        return probe.held.size()
    }

    boolean sharedHold(boolean on) {
        probe.hold.set(on)
        return on
    }

    boolean sharedFailNext() {
        probe.failNext.set(true)
        return true
    }

    int sharedRelease(boolean fail) {
        int released = 0
        HeldBatch next
        while ((next = probe.held.poll()) != null) {
            if (fail) {
                next.future.completeExceptionally(new IllegalStateException('the batch function failed'))
            } else {
                next.future.complete(SharedProbe.values(next.keys))
            }
            released++
        }
        return released
    }

    int sharedHits() {
        return probe.hits.get()
    }

    int sharedCoalesced() {
        return probe.coalesced.get()
    }

    int sharedMisses() {
        return probe.misses.get()
    }

    CompletionStage<SharedBox> sharedBox(String key, @Named('sharedValueLoader') DataLoader<String, String> loader) {
        return loader.load(key).thenApply { new SharedBox() }
    }

    Publisher<SharedEvent> sharedEvents(int count) {
        return Flux.range(0, count).map { new SharedEvent() }
    }
}

@CompileStatic
@Singleton
@Requires(property = 'tck.scenario', value = 'shared-data-loader')
class SharedLookingUpContributor implements GraphQLContextContributor {

    @Override
    void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
        request.executionInput.dataLoaderRegistry.getDataLoader('sharedValueLoader')
    }
}

@CompileStatic
@GraphQLType
class SharedEvent {
}

@CompileStatic
@GraphQLType
class SharedBox {
}

@CompileStatic
@Singleton
@GraphQLTypeResolver(SharedEvent)
@Requires(property = 'tck.scenario', value = 'shared-data-loader')
class SharedEventFields {

    CompletionStage<String> value(SharedEvent event, DataFetchingEnvironment environment) {
        return environment.<String, String> getDataLoader('sharedValueLoader').load('k')
    }
}

@CompileStatic
@Singleton
@GraphQLTypeResolver(SharedBox)
@Requires(property = 'tck.scenario', value = 'shared-data-loader')
class SharedBoxFields {

    private final SharedProbe probe

    SharedBoxFields(SharedProbe probe) {
        this.probe = probe
    }

    boolean met(SharedBox box) {
        probe.meeting.countDown()
        return probe.meeting.await(3, TimeUnit.SECONDS)
    }
}
