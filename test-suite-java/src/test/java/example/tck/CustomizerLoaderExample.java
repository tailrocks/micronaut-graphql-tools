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
package example.tck;

import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer;
import io.micronaut.context.annotation.Requires;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MutableHttpResponse;
import graphql.ExecutionInput;
import jakarta.inject.Singleton;
import org.dataloader.DataLoaderFactory;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Mono;

import java.util.concurrent.CompletableFuture;

/** The example of the DataLoader page: a customizer registers a loader in the registry of the input it receives. */
public final class CustomizerLoaderExample {

    private CustomizerLoaderExample() {
    }

    @Requires(property = "docs.example", value = "customizer-loader")
    // tag::customizer-loader[]
    @Singleton
    public static class BookCustomizer implements GraphQLExecutionInputCustomizer {

        @Override
        public Publisher<ExecutionInput> customize(ExecutionInput input, HttpRequest httpRequest,
                                                   MutableHttpResponse<String> httpResponse) {
            input.getDataLoaderRegistry().register("editionLoader", DataLoaderFactory.<Long, String>newDataLoader(
                    keys -> CompletableFuture.completedFuture(keys.stream().map(key -> "edition-" + key).toList())));
            return Mono.just(input);
        }
    }
    // end::customizer-loader[]
}
