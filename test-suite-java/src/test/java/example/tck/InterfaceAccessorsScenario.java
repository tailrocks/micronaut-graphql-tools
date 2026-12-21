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
import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.List;

/**
 * Fixtures for the TCK scenario {@code interface-accessors}: a hand-written record implements the interface that the generator writes
 * for an object type with {@code interfaceTypes}, {@code interfaceAccessors} {@code FLUENT} and {@code modelStyle} {@code BEAN}.
 */
public final class InterfaceAccessorsScenario {

    private InterfaceAccessorsScenario() {
    }

    // what the generator writes with interfaceAccessors FLUENT, whatever the model style is
    @Introspected
    @AccessorsStyle(readPrefixes = "")
    public interface AccessorCountry {
        String id();

        String name();

        String alpha2();

        boolean active();

        @Nullable String nickname();
    }

    public record AccessorCountryRecord(String id, String name, String alpha2, boolean active, @Nullable String nickname)
            implements AccessorCountry {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "tck.scenario", value = "interface-accessors")
    public static class Queries {

        public List<AccessorCountry> accessorCountries() {
            return List.of(
                    new AccessorCountryRecord("1", "Spain", "ES", true, "Iberia"),
                    new AccessorCountryRecord("2", "Peru", "PE", false, null));
        }
    }
}
