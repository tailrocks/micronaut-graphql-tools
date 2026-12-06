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
package example.unresolved

import groovy.transform.CompileStatic
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

/**
 * A resolver that matches the schema. The compilation of this source set is built with a schema directory or a client directory that
 * does not resolve (tasks {@code unresolvedSchemaDirTest} and {@code unresolvedClientDirTest}). Nothing compiles it into the application.
 */
@CompileStatic
@Singleton
@GraphQLRootResolver
class ShoutQuery {

    String shout() {
        return 'shout'
    }
}
