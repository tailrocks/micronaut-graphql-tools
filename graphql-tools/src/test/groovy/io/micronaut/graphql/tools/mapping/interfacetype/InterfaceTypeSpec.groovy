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
package io.micronaut.graphql.tools.mapping.interfacetype

import graphql.schema.idl.errors.SchemaProblem
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

/**
 * The rows of the interface behaviour that the binding corpus cannot state stay here: the failure is graphql-java's
 * {@link SchemaProblem}, not a binding finding. The other rows moved to the corpus cases abstract/interface-unmapped-class-error,
 * failure/interface-field-mapped-to-class, startup/interface-type-mapping-not-provided and failure/interface-field-unmapped-member (#1433).
 */
class InterfaceTypeSpec extends AbstractSpec {

    static final String SPEC_NAME = "InterfaceTypeSpec"

    @Requires(property = 'spec.name', value = SPEC_NAME + ".sdlMissingField")
    @Singleton
    @GraphQLRootResolver
    static class Query {
        Book book(String id) {
            return new Book(id: id)
        }
    }

    static interface IdentifiedSection {
        String getId()
    }

    static interface Section extends IdentifiedSection {
        String getId()

        String getTitle()
    }

    @GraphQLType
    static class Book {
        String id
        String title
    }

    @GraphQLType
    static class TextSection implements Section {
        String id
        String title
        String text
    }

    @GraphQLType
    static class MediaSection implements Section {
        String id
        String title
        String url
    }

    void "an SDL implementation that lacks a field of its interface is reported by graphql-java"() {
        given:
        startContext("""
schema {
  query: Query
}

type Query {
  book(id: ID!): Book
}

type Book {
  id: ID!
  title: String
  sections: [Section!]!
}

interface Section {
  id: String!
  title: String!
}

type TextSection implements Section {
  id: String!
  title: String!
  text: String!
}

type MediaSection implements Section {
  id: String!
  url: String!
}
""", SPEC_NAME + ".sdlMissingField")

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaProblem
        e.cause.message.contains("The object type 'MediaSection' [@")
        e.cause.message.contains("does not have a field 'title' required via interface 'Section' [@")
    }

    @Requires(property = 'spec.name', value = SPEC_NAME + ".sdlMissingField")
    @Singleton
    @GraphQLTypeResolver(Book.class)
    static class SdlMissingFieldResolver {
        List<Section> sections(Book book) {
            return []
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME + ".sdlMissingField")
    @Factory
    static class SdlMissingFieldDictionaryFactory {
        @Bean
        @Singleton
        GraphQLSchemaMappingDictionaryCustomizer schemaMappingDictionaryCustomizer() {
            return (schemaMappingDictionary) -> schemaMappingDictionary
                    .registerType("TextSection", TextSection.class)
                    .registerType("MediaSection", MediaSection.class)
        }
    }

}
