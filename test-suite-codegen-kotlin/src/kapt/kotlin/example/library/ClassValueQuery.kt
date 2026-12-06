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
package example.library

import example.generated.resolver.ClassValueQueryResolver
import io.micronaut.graphql.tools.`annotation`.GraphQLSchemaCoordinate
import jakarta.inject.Singleton

// Under kapt a Kotlin suspend override does not inherit the generated coordinate (#1275)
@Singleton
class ClassValueQuery : ClassValueQueryResolver {
    @GraphQLSchemaCoordinate("Query.class")
    override suspend fun classValue(): String = "keyword"
}
