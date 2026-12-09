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
package io.micronaut.graphql.tools.internal.resolver;

import graphql.schema.DataFetchingEnvironment;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.type.Executable;
import io.micronaut.graphql.tools.internal.wiring.GeneratedBindingsIndex;

import java.util.List;
import java.util.Objects;

/** Invokes an accepted generated resolver call without a nullable-candidate branch on the ordinary fetcher path. */
@Internal
public final class GeneratedResolverDataFetcher extends MicronautExecutableMethodDataFetcher {

    private final GeneratedBindingsIndex.ResolverBinding generatedBinding;

    /**
     * @param executable the selected Micronaut resolver method
     * @param argumentDefinitions its planned parameter slots
     * @param instance the resolver bean, or {@code null} for a source or per-call resolver
     * @param generatedBinding the generated call accepted for this method
     */
    public GeneratedResolverDataFetcher(Executable<Object, ?> executable, List<ArgumentDefinition> argumentDefinitions,
                                        @Nullable Object instance, GeneratedBindingsIndex.ResolverBinding generatedBinding) {
        super(executable, argumentDefinitions, instance, null);
        this.generatedBinding = Objects.requireNonNull(generatedBinding, "generatedBinding");
    }

    @Override
    public Object get(DataFetchingEnvironment environment) throws Exception {
        return invokeGenerated(environment, generatedBinding);
    }
}
