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

import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderCache;
import jakarta.inject.Singleton;

import java.util.List;

// tag::invalidation[]
@Singleton
class CatalogEvents {

    private final GraphQLSharedLoaderCache cache;

    CatalogEvents(GraphQLSharedLoaderCache cache) {
        this.cache = cache;
    }

    void onCategoryChanged(String categoryId) {
        cache.invalidate("categoryLoader", categoryId);
    }

    void onCategoriesChanged(List<String> categoryIds) {
        cache.invalidate("categoryLoader", categoryIds);
    }

    void onCatalogReloaded() {
        cache.invalidateAll("categoryLoader");
    }
}
// end::invalidation[]
