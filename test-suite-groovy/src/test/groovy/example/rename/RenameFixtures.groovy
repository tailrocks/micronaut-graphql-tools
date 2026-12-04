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
import groovy.transform.CompileStatic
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
@CompileStatic
@Factory
class RenameFixtures {

    // @GraphQLField(name) on a method, a property and a getter, for fields named like keywords or Object methods
    static final String MEMBERS = 'rename-members'
    // a renamed member and a property for one field
    static final String CLASH = 'rename-clash'
    // @GraphQLSchemaCoordinate on resolver methods with other names
    static final String COORDINATES = 'rename-coordinates'
    // @GraphQLField(name) on an enum constant, for a value named like a keyword
    static final String ENUM_VALUES = 'rename-enum-values'
    // @GraphQLField(name) on an input property and @GraphQLArgument on an argument, both named like keywords
    static final String INPUTS = 'rename-inputs'
    // getX and isX resolver methods (micronaut.graphql.tools.resolver-accessor-prefixes)
    static final String PREFIXES = 'rename-prefixes'

    @Bean
    @Singleton
    @Requires(env = RenameFixtures.MEMBERS)
    GraphQLTypeDefinitionRegistryCustomizer membersSchema() {
        return { registry ->
            registry.merge(new SchemaParser().parse(
                    'type Parcel { id: ID! class: String! hashCode: Int! headline: String! tagline: String! ' +
                            'new(prefix: String!): String! }\n' +
                            'extend type Query { parcel: Parcel }\n'))
        } as GraphQLTypeDefinitionRegistryCustomizer
    }

    @Bean
    @Singleton
    @Requires(env = RenameFixtures.CLASH)
    GraphQLTypeDefinitionRegistryCustomizer clashSchema() {
        return { registry ->
            registry.merge(new SchemaParser().parse(
                    'type Slip { title: String! }\n' +
                            'extend type Query { slip: Slip }\n'))
        } as GraphQLTypeDefinitionRegistryCustomizer
    }

    @Bean
    @Singleton
    @Requires(env = RenameFixtures.COORDINATES)
    GraphQLTypeDefinitionRegistryCustomizer coordinatesSchema() {
        return { registry ->
            registry.merge(new SchemaParser().parse(
                    'type Parcel { id: ID! class: String! hashCode: Int! headline: String! tagline: String! new(prefix: String!): String! }\n' +
                            'extend type Query { parcel: Parcel default: String! }\n'))
        } as GraphQLTypeDefinitionRegistryCustomizer
    }

    @Bean
    @Singleton
    @Requires(env = RenameFixtures.ENUM_VALUES)
    GraphQLTypeDefinitionRegistryCustomizer enumValuesSchema() {
        return { registry ->
            registry.merge(new SchemaParser().parse(
                    'enum Kind { FAST class default }\n' +
                            'extend type Query { kind: Kind! echo(kind: Kind!): Kind! }\n'))
        } as GraphQLTypeDefinitionRegistryCustomizer
    }

    @Bean
    @Singleton
    @Requires(env = RenameFixtures.INPUTS)
    GraphQLTypeDefinitionRegistryCustomizer inputsSchema() {
        return { registry ->
            registry.merge(new SchemaParser().parse(
                    'input Rule { case: String! title: String }\n' +
                            'input Pair { b: String! }\n' +
                            'extend type Query { describe(rule: Rule!, default: Int!): String! pair(pair: Pair!): String! }\n'))
        } as GraphQLTypeDefinitionRegistryCustomizer
    }

    @Bean
    @Singleton
    @Requires(env = RenameFixtures.PREFIXES)
    GraphQLTypeDefinitionRegistryCustomizer prefixesSchema() {
        return { registry ->
            registry.merge(new SchemaParser().parse(
                    'type Parcel { id: ID! author: String! active: Boolean! }\n' +
                            'extend type Query { parcel: Parcel stamp: String! }\n'))
        } as GraphQLTypeDefinitionRegistryCustomizer
    }

}

// tag::parcel[]
@CompileStatic
@GraphQLType
class Parcel {

    String id = '1'

    @GraphQLField('headline')
    String title = 'Fragile'

    private String subtitle = 'Handle with care'

    @GraphQLField('tagline')
    String getSubtitle() {
        return subtitle
    }

    @GraphQLField('class')
    String kind() {
        return 'parcel'
    }

    @GraphQLField('hashCode')
    int digest() {
        return 42
    }

    @GraphQLField('new')
    String create(String prefix) {
        return prefix + ' parcel'
    }

}
// end::parcel[]

@CompileStatic
@Requires(env = RenameFixtures.MEMBERS)
@Singleton
@GraphQLRootResolver
class ParcelQuery {

    Parcel parcel() {
        return new Parcel()
    }

}

@CompileStatic
@GraphQLType
class Slip {

    String title = 'title'

    @GraphQLField('title')
    String heading() {
        return 'heading'
    }

}

@CompileStatic
@Requires(env = RenameFixtures.CLASH)
@Singleton
@GraphQLRootResolver
class SlipQuery {

    Slip slip() {
        return new Slip()
    }

}

@CompileStatic
@GraphQLType
class CoordinateParcel {
    String id = '1'
}

@CompileStatic
@Requires(env = RenameFixtures.COORDINATES)
@Singleton
@GraphQLRootResolver
class CoordinateQuery {

    @GraphQLSchemaCoordinate('Query.parcel')
    CoordinateParcel fetchParcel() {
        return new CoordinateParcel()
    }

    @GraphQLSchemaCoordinate('Query.default')
    String defaultValue() {
        return 'plain'
    }

}

@CompileStatic
@Requires(env = RenameFixtures.COORDINATES)
@Singleton
@GraphQLTypeResolver(CoordinateParcel)
class CoordinateParcelResolver {

    @GraphQLSchemaCoordinate('Parcel.class')
    String kind(CoordinateParcel parcel) {
        return 'parcel'
    }

    @GraphQLSchemaCoordinate('Parcel.hashCode')
    int digest(CoordinateParcel parcel) {
        return 42
    }

    @GraphQLSchemaCoordinate('Parcel.new')
    String create(CoordinateParcel parcel, String prefix) {
        return prefix + ' parcel'
    }

    @GraphQLSchemaCoordinate('Parcel.headline')
    String title(CoordinateParcel parcel) {
        return 'Fragile'
    }

    @GraphQLSchemaCoordinate('Parcel.tagline')
    String subtitle(CoordinateParcel parcel) {
        return 'Handle with care'
    }

}

@CompileStatic
@GraphQLType
class PrefixParcel {
    String id = '1'
}

@CompileStatic
@Requires(env = RenameFixtures.PREFIXES)
@Singleton
@GraphQLRootResolver
class PrefixQuery {

    PrefixParcel parcel() {
        return new PrefixParcel()
    }

    String getStamp() {
        return 'stamped'
    }

}

@CompileStatic
@Requires(env = RenameFixtures.PREFIXES)
@Singleton
@GraphQLTypeResolver(PrefixParcel)
class PrefixParcelResolver {

    String getAuthor(PrefixParcel parcel) {
        return 'Jane'
    }

    boolean isActive(PrefixParcel parcel) {
        return true
    }

}

@Introspected
enum Kind {
    FAST,
    @GraphQLField('class') CLASS_VALUE,
    @GraphQLField('default') DEFAULT_VALUE
}

@CompileStatic
@Requires(env = RenameFixtures.ENUM_VALUES)
@Singleton
@GraphQLRootResolver
class KindQuery {

    Kind kind() {
        return Kind.CLASS_VALUE
    }

    Kind echo(Kind kind) {
        return kind
    }

}

@Introspected
class Rule {

    @GraphQLField('case')
    String caseValue

    String title

}

@Introspected
class Pair {

    String b

    @GraphQLField('b')
    String renamed

}

@CompileStatic
@Requires(env = RenameFixtures.INPUTS)
@Singleton
@GraphQLRootResolver
class RuleQuery {

    String describe(Rule rule, @GraphQLArgument('default') int defaultValue) {
        return "${rule.caseValue}:${rule.title}:${defaultValue}"
    }

    String pair(Pair pair) {
        return "${pair.renamed}:${pair.b}"
    }

}
