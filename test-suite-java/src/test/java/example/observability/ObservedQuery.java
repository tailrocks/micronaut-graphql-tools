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
package example.observability;

import io.micrometer.core.annotation.Timed;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.tracing.annotation.NewSpan;
import io.micronaut.tracing.annotation.SpanTag;
import jakarta.inject.Singleton;
import org.dataloader.DataLoader;
import org.dataloader.MappedBatchLoader;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.stream.Collectors;

@Requires(env = ObservabilityFixtures.OBSERVED)
@Singleton
@GraphQLRootResolver
public class ObservedQuery {

    public String observedHello() {
        return "world";
    }

    public ObservedBook observedBook() {
        return new ObservedBook("T");
    }

    // tag::newspan[]
    @NewSpan("observed.work")
    public String observedTraced() {
        return "traced";
    }

    @NewSpan("observed.tagged")
    public String observedTagged(@SpanTag("observed.value") String value) {
        return value;
    }
    // end::newspan[]

    // tag::timed[]
    @Timed("observed.timed")
    public String observedTimed() {
        return "timed";
    }
    // end::timed[]

    public CompletionStage<String> observedLoaded(DataLoader<Long, String> loader) {
        return loader.load(1L);
    }

    // the batch function of observedLoaded: the observers of the data loader timing wrap it
    @Requires(env = ObservabilityFixtures.OBSERVED)
    @Singleton
    public static class ObservedTitles implements MappedBatchLoader<Long, String> {

        @Override
        public CompletionStage<Map<Long, String>> load(Set<Long> keys) {
            return CompletableFuture.completedFuture(keys.stream().collect(Collectors.toMap(key -> key, key -> "title-" + key)));
        }
    }

    @Introspected
    public record ObservedBook(String title) {
    }

}
