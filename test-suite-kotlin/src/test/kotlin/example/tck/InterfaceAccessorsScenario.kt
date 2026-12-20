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

import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

// The interface that the generator writes for an object type with interfaceTypes: Kotlin declares properties whatever interfaceAccessors
// and modelStyle are, so a data class implements it in one line.
@Introspected
interface AccessorCountry {
    val id: String
    val name: String
    val alpha2: String
    val active: Boolean
    val nickname: String?
}

data class AccessorCountryRecord(
    override val id: String,
    override val name: String,
    override val alpha2: String,
    override val active: Boolean,
    override val nickname: String?,
) : AccessorCountry

@Singleton
@GraphQLRootResolver
@Requires(property = "tck.scenario", value = "interface-accessors")
class AccessorCountryQueries {

    fun accessorCountries(): List<AccessorCountry> = listOf(
        AccessorCountryRecord("1", "Spain", "ES", true, "Iberia"),
        AccessorCountryRecord("2", "Peru", "PE", false, null),
    )
}
