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

import jakarta.inject.Singleton
import groovy.transform.CompileStatic
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

// The fixtures of the TCK scenario `schema-comments-as-descriptions`.
@CompileStatic
class SchemaCommentsAsDescriptionsScenario {

    @Introspected
    enum Level {
        LOW, HIGH
    }

    @Introspected
    static class Shelf {

        String getName() {
            return 'Oak'
        }

        String getTag() {
            return 't'
        }

        Level getLevel() {
            return Level.LOW
        }
    }
}

@CompileStatic
@Singleton
@GraphQLRootResolver
@Requires(property = 'tck.scenario', value = 'schema-comments-as-descriptions')
class SchemaCommentsQueries {

    SchemaCommentsAsDescriptionsScenario.Shelf shelf() {
        return new SchemaCommentsAsDescriptionsScenario.Shelf()
    }
}

@CompileStatic
@Singleton
@GraphQLTypeResolver(SchemaCommentsAsDescriptionsScenario.Shelf)
@Requires(property = 'tck.scenario', value = 'schema-comments-as-descriptions')
class ShelfResolvers {

    Integer count(SchemaCommentsAsDescriptionsScenario.Shelf shelf, Integer n) {
        return n == null ? 0 : n
    }
}
