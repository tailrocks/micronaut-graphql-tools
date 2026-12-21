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
package example.persistedqueries

import graphql.schema.idl.SchemaParser
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer
import io.micronaut.graphql.tools.persisted.PersistedQueryStore
import jakarta.inject.Singleton

// An application with one query, and, in the environment of the store, a PersistedQueryStore bean that holds the documents of an
// allow-list (#1839).

const val PERSISTED_QUERIES_ENVIRONMENT = "persisted-queries"
const val PERSISTED_QUERIES_STORE_ENVIRONMENT = "persisted-queries-store"

@Factory
class PersistedQueryFixtures {

    @Bean
    @Singleton
    @Requires(env = [PERSISTED_QUERIES_ENVIRONMENT])
    fun schema() = GraphQLTypeDefinitionRegistryCustomizer { registry ->
        registry.merge(SchemaParser().parse("extend type Query { persistedHello: String }\n"))
    }
}

@Singleton
@GraphQLRootResolver
@Requires(env = [PERSISTED_QUERIES_ENVIRONMENT])
class PersistedQueries {

    fun persistedHello(): String = "world"
}

// tag::store[]
@Singleton
@Requires(env = [PERSISTED_QUERIES_STORE_ENVIRONMENT])
class TrustedDocuments : PersistedQueryStore {

    // the SHA-256 of the text, as lower-case hexadecimal, is the key; a generated manifest of a client build is the usual source
    private val documents = mapOf(
        "29be089d0cfd58a9272f0238f0291483cf579fb0271a535a173fdf64787e9f41" to "{ persistedHello }"
    )

    override fun find(hash: String): String? = documents[hash]
}
// end::store[]
