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

import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

/**
 * The fixtures of the TCK scenario {@code field-timeout}: a field whose stage never completes, a field that completes
 * after its timeout, and a field that is complete at once.
 */
@Singleton
@GraphQLRootResolver
@Requires(property = "tck.scenario", value = "field-timeout")
public class FieldTimeoutScenario {

    public CompletionStage<String> fieldTimeoutSlow() {
        return new CompletableFuture<>();
    }

    public CompletionStage<String> fieldTimeoutLate() {
        return new CompletableFuture<String>().completeOnTimeout("late", 700, TimeUnit.MILLISECONDS);
    }

    public CompletionStage<String> fieldTimeoutRequired() {
        return new CompletableFuture<>();
    }

    public String fieldTimeoutSibling() {
        return "sibling";
    }
}
