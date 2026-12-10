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
package example.observability

import io.micrometer.core.annotation.Timed
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.tracing.annotation.NewSpan
import io.micronaut.tracing.annotation.SpanTag
import jakarta.inject.Singleton
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Requires(env = [OBSERVED])
@Singleton
@GraphQLRootResolver
open class ObservedQuery {

    open fun observedHello(): String = "world"

    open fun observedBook(): ObservedBook = ObservedBook("T")

    // tag::newspan[]
    @NewSpan("observed.work")
    open fun observedTraced(): String = "traced"

    @NewSpan("observed.tagged")
    open fun observedTagged(@SpanTag("observed.value") value: String): String = value
    // end::newspan[]

    // tag::timed[]
    @Timed("observed.timed")
    open fun observedTimed(): String = "timed"
    // end::timed[]

    open fun observedLoaded(loader: DataLoader<Long, String>): CompletionStage<String> = loader.load(1L)
}

// the batch function of observedLoaded: the observers of the data loader timing wrap it
@Requires(env = [OBSERVED])
@Singleton
open class ObservedTitles : MappedBatchLoader<Long, String> {

    override fun load(keys: Set<Long>): CompletionStage<Map<Long, String>> =
        CompletableFuture.completedFuture(keys.associateWith { "title-$it" })
}

@Introspected
data class ObservedBook(val title: String)
