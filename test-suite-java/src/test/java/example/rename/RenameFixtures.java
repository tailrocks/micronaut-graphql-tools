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
package example.rename;

import graphql.schema.idl.SchemaParser;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer;
import io.micronaut.graphql.tools.annotation.GraphQLArgument;
import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

// The ways to bind a field to a member with another name (#107): @GraphQLField(name) on the members of the type, a
// coordinate on resolver methods, and the accessor prefixes.
@Factory
public class RenameFixtures {

    // @GraphQLField(name) on a method, a field and a getter, for fields named like Java keywords or Object methods
    public static final String MEMBERS = "rename-members";
    // a renamed member and a getter for one field
    public static final String CLASH = "rename-clash";
    // @GraphQLSchemaCoordinate on resolver methods with other names
    public static final String COORDINATES = "rename-coordinates";
    // @GraphQLField(name) on an enum constant, for a value named like a Java keyword
    public static final String ENUM_VALUES = "rename-enum-values";
    // @GraphQLField(name) on an input field and @GraphQLArgument on an argument, both named like Java keywords
    public static final String INPUTS = "rename-inputs";
    // an input field and an argument with ordinary names, bound as before
    public static final String PLAIN_INPUTS = "rename-plain-inputs";
    // getX and isX resolver methods (micronaut.graphql.tools.resolver-accessor-prefixes)
    public static final String PREFIXES = "rename-prefixes";

    @Bean
    @Singleton
    @Requires(env = MEMBERS)
    GraphQLTypeDefinitionRegistryCustomizer membersSchema() {
        return registry -> registry.merge(new SchemaParser().parse(
                "type Parcel { id: ID! class: String! hashCode: Int! headline: String! tagline: String! "
                        + "new(prefix: String!): String! }\n"
                        + "extend type Query { parcel: Parcel }\n"));
    }

    @Bean
    @Singleton
    @Requires(env = CLASH)
    GraphQLTypeDefinitionRegistryCustomizer clashSchema() {
        return registry -> registry.merge(new SchemaParser().parse(
                "type Slip { title: String! }\n"
                        + "extend type Query { slip: Slip }\n"));
    }

    @Bean
    @Singleton
    @Requires(env = COORDINATES)
    GraphQLTypeDefinitionRegistryCustomizer coordinatesSchema() {
        return registry -> registry.merge(new SchemaParser().parse(
                "type Parcel { id: ID! class: String! hashCode: Int! headline: String! tagline: String! new(prefix: String!): String! }\n"
                        + "extend type Query { parcel: Parcel default: String! }\n"));
    }

    @Bean
    @Singleton
    @Requires(env = ENUM_VALUES)
    GraphQLTypeDefinitionRegistryCustomizer enumValuesSchema() {
        return registry -> registry.merge(new SchemaParser().parse(
                "enum Kind { FAST class default }\n"
                        + "extend type Query { kind: Kind! echo(kind: Kind!): Kind! }\n"));
    }

    @Bean
    @Singleton
    @Requires(env = INPUTS)
    GraphQLTypeDefinitionRegistryCustomizer inputsSchema() {
        return registry -> registry.merge(new SchemaParser().parse(
                "input Rule { case: String! title: String }\n"
                        + "extend type Query { describe(rule: Rule!, default: Int!): String! }\n"));
    }

    @Bean
    @Singleton
    @Requires(env = PLAIN_INPUTS)
    GraphQLTypeDefinitionRegistryCustomizer plainInputsSchema() {
        return registry -> registry.merge(new SchemaParser().parse(
                "input Label { text: String! note: String }\n"
                        + "extend type Query { tag(label: Label!, count: Int!): String! }\n"));
    }

    @Bean
    @Singleton
    @Requires(env = PREFIXES)
    GraphQLTypeDefinitionRegistryCustomizer prefixesSchema() {
        return registry -> registry.merge(new SchemaParser().parse(
                "type Parcel { id: ID! author: String! active: Boolean! }\n"
                        + "extend type Query { parcel: Parcel stamp: String! }\n"));
    }

// tag::parcel[]
    @GraphQLType
    public static class Parcel {

        @GraphQLField("headline")
        private final String title = "Fragile";

        private final String subtitle = "Handle with care";

        public String getId() {
            return "1";
        }

        public String getTitle() {
            return title;
        }

        @GraphQLField("tagline")
        public String getSubtitle() {
            return subtitle;
        }

        @GraphQLField("class")
        public String kind() {
            return "parcel";
        }

        @GraphQLField("hashCode")
        public int digest() {
            return 42;
        }

        @GraphQLField("new")
        public String create(String prefix) {
            return prefix + " parcel";
        }

    }
// end::parcel[]

    @Requires(env = MEMBERS)
    @Singleton
    @GraphQLRootResolver
    public static class ParcelQuery {

        public Parcel parcel() {
            return new Parcel();
        }

    }

    @GraphQLType
    public static class Slip {

        public String getTitle() {
            return "title";
        }

        @GraphQLField("title")
        public String heading() {
            return "heading";
        }

    }

    @Requires(env = CLASH)
    @Singleton
    @GraphQLRootResolver
    public static class SlipQuery {

        public Slip slip() {
            return new Slip();
        }

    }

    @GraphQLType
    public static class CoordinateParcel {

        public String getId() {
            return "1";
        }

    }

    @Requires(env = COORDINATES)
    @Singleton
    @GraphQLRootResolver
    public static class CoordinateQuery {

        @GraphQLSchemaCoordinate("Query.parcel")
        public CoordinateParcel fetchParcel() {
            return new CoordinateParcel();
        }

        @GraphQLSchemaCoordinate("Query.default")
        public String defaultValue() {
            return "plain";
        }

    }

    @Requires(env = COORDINATES)
    @Singleton
    @GraphQLTypeResolver(CoordinateParcel.class)
    public static class CoordinateParcelResolver {

        @GraphQLSchemaCoordinate("Parcel.class")
        public String kind(CoordinateParcel parcel) {
            return "parcel";
        }

        @GraphQLSchemaCoordinate("Parcel.hashCode")
        public int digest(CoordinateParcel parcel) {
            return 42;
        }

        @GraphQLSchemaCoordinate("Parcel.new")
        public String create(CoordinateParcel parcel, String prefix) {
            return prefix + " parcel";
        }

        @GraphQLSchemaCoordinate("Parcel.headline")
        public String title(CoordinateParcel parcel) {
            return "Fragile";
        }

        @GraphQLSchemaCoordinate("Parcel.tagline")
        public String subtitle(CoordinateParcel parcel) {
            return "Handle with care";
        }

    }

    @Introspected
    public enum Kind {
        FAST,
        @GraphQLField("class") CLASS_VALUE,
        @GraphQLField("default") DEFAULT_VALUE
    }

    @Requires(env = ENUM_VALUES)
    @Singleton
    @GraphQLRootResolver
    public static class KindQuery {

        public Kind kind() {
            return Kind.CLASS_VALUE;
        }

        public Kind echo(Kind kind) {
            return kind;
        }

    }

    @GraphQLType
    public static class PrefixParcel {

        public String getId() {
            return "1";
        }

    }

    @Requires(env = PREFIXES)
    @Singleton
    @GraphQLRootResolver
    public static class PrefixQuery {

        public PrefixParcel parcel() {
            return new PrefixParcel();
        }

        public String getStamp() {
            return "stamped";
        }

    }

    @Requires(env = PREFIXES)
    @Singleton
    @GraphQLTypeResolver(PrefixParcel.class)
    public static class PrefixParcelResolver {

        public String getAuthor(PrefixParcel parcel) {
            return "Jane";
        }

        public boolean isActive(PrefixParcel parcel) {
            return true;
        }

    }

    @Introspected
    public record Rule(@GraphQLField("case") String caseValue, String title) {
    }

    @Requires(env = INPUTS)
    @Singleton
    @GraphQLRootResolver
    public static class RuleQuery {

        public String describe(Rule rule, @GraphQLArgument("default") int defaultValue) {
            return rule.caseValue() + ":" + rule.title() + ":" + defaultValue;
        }

    }

    @Introspected
    public record Label(String text, String note) {
    }

    @Requires(env = PLAIN_INPUTS)
    @Singleton
    @GraphQLRootResolver
    public static class LabelQuery {

        public String tag(Label label, int count) {
            return label.text() + ":" + label.note() + ":" + count;
        }

    }

}
