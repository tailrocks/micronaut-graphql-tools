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
package io.micronaut.graphql.tools.internal.execution.shared;

import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderCache;
import io.micronaut.graphql.tools.internal.RequiresLibraryGraphQL;
import io.micronaut.graphql.tools.internal.execution.DataLoaderTable;
import jakarta.inject.Singleton;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** Reaches the shared cache of a loader through the table of loaders, by name. */
@Internal
@Singleton
@RequiresLibraryGraphQL
final class DefaultGraphQLSharedLoaderCache implements GraphQLSharedLoaderCache {

    private final DataLoaderTable table;

    DefaultGraphQLSharedLoaderCache(DataLoaderTable table) {
        this.table = table;
    }

    @Override
    public void invalidate(String loader, Object key) {
        table.invalidateKeys(loader, List.of(Objects.requireNonNull(key, "key")));
    }

    @Override
    public void invalidate(String loader, Collection<?> keys) {
        Objects.requireNonNull(keys, "keys");
        // Not keys.contains(null): List.of, List.copyOf and Set.of reject a null query with a NullPointerException.
        for (Object key : keys) {
            if (key == null) {
                throw new IllegalArgumentException("A key to invalidate is null");
            }
        }
        table.invalidateKeys(loader, keys);
    }

    @Override
    public void invalidateAll(String loader) {
        table.invalidateAll(loader);
    }

    @Override
    public void invalidateAll() {
        table.invalidateAll();
    }

}
