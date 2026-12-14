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
import io.micronaut.core.annotation.Introspected;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

/**
 * The fixtures of the TCK scenario {@code schema-comments-as-descriptions}: the {@code #} comments of the schema file are
 * the descriptions of the types, fields, arguments and enum values in introspection.
 */
public final class SchemaCommentsAsDescriptionsScenario {

    private SchemaCommentsAsDescriptionsScenario() {
    }

    @Introspected
    public enum Level {
        LOW, HIGH
    }

    @Introspected
    public static class Shelf {

        public String getName() {
            return "Oak";
        }

        public String getTag() {
            return "t";
        }

        public Level getLevel() {
            return Level.LOW;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "tck.scenario", value = "schema-comments-as-descriptions")
    public static class SchemaCommentsQueries {

        public Shelf shelf() {
            return new Shelf();
        }
    }

    @Singleton
    @GraphQLTypeResolver(Shelf.class)
    @Requires(property = "tck.scenario", value = "schema-comments-as-descriptions")
    public static class ShelfResolvers {

        public Integer count(Shelf shelf, Integer n) {
            return n == null ? 0 : n;
        }
    }

}
