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
package example.rename

import graphql.schema.idl.SchemaParser
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer
import io.micronaut.graphql.tools.annotation.GraphQLArgument
import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

// The ways to bind a field to a member with another name (#107): @GraphQLField(name) on the members of the type, a
// coordinate on resolver methods, and the accessor prefixes.

// @GraphQLField(name) on a function, a property and a getter, for fields named like keywords or Object methods
const val RENAME_MEMBERS = "rename-members"

// a renamed member and a property for one field
const val RENAME_CLASH = "rename-clash"

// @GraphQLSchemaCoordinate on resolver methods with other names
const val RENAME_COORDINATES = "rename-coordinates"

// @GraphQLField(name) on an enum constant, for a value named like a keyword
const val RENAME_ENUM_VALUES = "rename-enum-values"

// @GraphQLField(name) on an input property and @GraphQLArgument on an argument, both named like keywords
const val RENAME_INPUTS = "rename-inputs"

// getX and isX resolver methods (micronaut.graphql.tools.resolver-accessor-prefixes)
const val RENAME_PREFIXES = "rename-prefixes"

@Factory
class RenameFixtures {

    @Bean
    @Singleton
    @Requires(env = [RENAME_MEMBERS])
    fun membersSchema() = GraphQLTypeDefinitionRegistryCustomizer { registry ->
        registry.merge(
            SchemaParser().parse(
                "type Parcel { id: ID! class: String! hashCode: Int! headline: String! tagline: String! " +
                    "new(prefix: String!): String! }\n" +
                    "extend type Query { parcel: Parcel }\n"
            )
        )
    }

    @Bean
    @Singleton
    @Requires(env = [RENAME_CLASH])
    fun clashSchema() = GraphQLTypeDefinitionRegistryCustomizer { registry ->
        registry.merge(
            SchemaParser().parse(
                "type Slip { title: String! }\n" +
                    "extend type Query { slip: Slip }\n"
            )
        )
    }

    @Bean
    @Singleton
    @Requires(env = [RENAME_COORDINATES])
    fun coordinatesSchema() = GraphQLTypeDefinitionRegistryCustomizer { registry ->
        registry.merge(
            SchemaParser().parse(
                "type Parcel { id: ID! class: String! hashCode: Int! headline: String! tagline: String! new(prefix: String!): String! }\n" +
                    "extend type Query { parcel: Parcel default: String! }\n"
            )
        )
    }

    @Bean
    @Singleton
    @Requires(env = [RENAME_ENUM_VALUES])
    fun enumValuesSchema() = GraphQLTypeDefinitionRegistryCustomizer { registry ->
        registry.merge(
            SchemaParser().parse(
                "enum Kind { FAST class default }\n" +
                    "extend type Query { kind: Kind! echo(kind: Kind!): Kind! }\n"
            )
        )
    }

    @Bean
    @Singleton
    @Requires(env = [RENAME_PREFIXES])
    fun prefixesSchema() = GraphQLTypeDefinitionRegistryCustomizer { registry ->
        registry.merge(
            SchemaParser().parse(
                "type Parcel { id: ID! author: String! active: Boolean! }\n" +
                    "extend type Query { parcel: Parcel stamp: String! }\n"
            )
        )
    }
}

// tag::parcel[]
@GraphQLType
class Parcel {

    val id: String = "1"

    @GraphQLField("headline")
    val title: String = "Fragile"

    @get:GraphQLField("tagline")
    val subtitle: String = "Handle with care"

    @GraphQLField("class")
    fun kind(): String = "parcel"

    @GraphQLField("hashCode")
    fun digest(): Int = 42

    @GraphQLField("new")
    fun create(prefix: String): String = "$prefix parcel"
}
// end::parcel[]

@Requires(env = [RENAME_MEMBERS])
@Singleton
@GraphQLRootResolver
open class ParcelQuery {

    open fun parcel(): Parcel = Parcel()
}

@GraphQLType
class Slip {

    val title: String = "title"

    @GraphQLField("title")
    fun heading(): String = "heading"
}

@Requires(env = [RENAME_CLASH])
@Singleton
@GraphQLRootResolver
open class SlipQuery {

    open fun slip(): Slip = Slip()
}

@GraphQLType
class CoordinateParcel {
    val id: String = "1"
}

@Requires(env = [RENAME_COORDINATES])
@Singleton
@GraphQLRootResolver
open class CoordinateQuery {

    @GraphQLSchemaCoordinate("Query.parcel")
    open fun fetchParcel(): CoordinateParcel = CoordinateParcel()

    @GraphQLSchemaCoordinate("Query.default")
    open fun defaultValue(): String = "plain"
}

@Requires(env = [RENAME_COORDINATES])
@Singleton
@GraphQLTypeResolver(CoordinateParcel::class)
open class CoordinateParcelResolver {

    @GraphQLSchemaCoordinate("Parcel.class")
    open fun kind(parcel: CoordinateParcel): String = "parcel"

    @GraphQLSchemaCoordinate("Parcel.hashCode")
    open fun digest(parcel: CoordinateParcel): Int = 42

    @GraphQLSchemaCoordinate("Parcel.new")
    open fun create(parcel: CoordinateParcel, prefix: String): String = "$prefix parcel"

    @GraphQLSchemaCoordinate("Parcel.headline")
    open fun title(parcel: CoordinateParcel): String = "Fragile"

    @GraphQLSchemaCoordinate("Parcel.tagline")
    open fun subtitle(parcel: CoordinateParcel): String = "Handle with care"
}

@GraphQLType
class PrefixParcel {
    val id: String = "1"
}

@Requires(env = [RENAME_PREFIXES])
@Singleton
@GraphQLRootResolver
open class PrefixQuery {

    open fun parcel(): PrefixParcel = PrefixParcel()

    open fun getStamp(): String = "stamped"
}

@Requires(env = [RENAME_PREFIXES])
@Singleton
@GraphQLTypeResolver(PrefixParcel::class)
open class PrefixParcelResolver {

    open fun getAuthor(parcel: PrefixParcel): String = "Jane"

    open fun isActive(parcel: PrefixParcel): Boolean = true
}

@Introspected
enum class Kind {
    FAST,

    @GraphQLField("class")
    CLASS_VALUE,

    @GraphQLField("default")
    DEFAULT_VALUE
}

@Requires(env = [RENAME_ENUM_VALUES])
@Singleton
@GraphQLRootResolver
open class KindQuery {

    open fun kind(): Kind = Kind.CLASS_VALUE

    open fun echo(kind: Kind): Kind = kind
}

@Requires(env = [RENAME_INPUTS])
@Factory
class InputNamesSchema {

    @Bean
    @Singleton
    fun inputsSchema() = GraphQLTypeDefinitionRegistryCustomizer { registry ->
        registry.merge(
            SchemaParser().parse(
                "input Rule { case: String! title: String }\n" +
                    "extend type Query { describe(rule: Rule!, default: Int!): String! }\n"
            )
        )
    }
}

@Introspected
data class Rule(
    @get:GraphQLField("case") val caseValue: String,
    val title: String? = null
)

@Requires(env = [RENAME_INPUTS])
@Singleton
@GraphQLRootResolver
open class RuleQuery {

    open fun describe(rule: Rule, @GraphQLArgument("default") defaultValue: Int): String =
        "${rule.caseValue}:${rule.title}:$defaultValue"
}
