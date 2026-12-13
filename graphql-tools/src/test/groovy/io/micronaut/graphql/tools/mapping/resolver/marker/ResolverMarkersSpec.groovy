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
package io.micronaut.graphql.tools.mapping.resolver.marker

import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.AnnotationMetadata
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.binding.internal.meta.ResolverContracts
import io.micronaut.graphql.tools.binding.internal.model.ResolverMarkers
import io.micronaut.graphql.tools.resolver.MutationResolver
import io.micronaut.graphql.tools.resolver.QueryResolver
import io.micronaut.graphql.tools.resolver.TypeResolver
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language

class ResolverMarkersSpec extends AbstractSpec {

    static final String SPEC_NAME = "ResolverMarkersSpec"

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
  mutation: Mutation
}

type Query {
  book(id: ID!): Book
  stock: String!
}

type Mutation {
  stock: String!
}

type Book {
  id: ID!
  title: String!
  summary: String!
}
"""

    void "a class that implements a contract without a scope annotation is not a bean"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        expect:
        !applicationContext.containsBean(UnscopedBookQuery)
        !applicationContext.containsBean(UnscopedBookResolver)
        applicationContext.containsBean(BookQuery)
        applicationContext.containsBean(BookResolver)
    }

    void "the visitor records the operation, the source type and the contract methods in the annotation metadata"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        AnnotationMetadata query = applicationContext.getBeanDefinition(BookQuery).annotationMetadata
        AnnotationMetadata type = applicationContext.getBeanDefinition(BookResolver).annotationMetadata
        AnnotationMetadata stock = applicationContext.getBeanDefinition(StockMutation).annotationMetadata

        then:
        query.stringValues(ResolverContracts, 'operations').toList() == ['query']
        query.stringValues(ResolverContracts, 'contractMethods').toList() == ['query||book/1']
        type.classValues(ResolverContracts, 'value').toList() == [Book]
        type.stringValues(ResolverContracts, 'declaredBy').toList() == [TypeResolver.name]
        type.stringValues(ResolverContracts, 'contractMethods').toList() == ["|${Book.name}|summary/1".toString()]
        stock.stringValues(ResolverContracts, 'operations').toList() == ['mutation']
        stock.stringValues(ResolverContracts, 'contractMethods').toList() == []
    }

    void "a contract method is matched by its name and its number of parameters"() {
        given:
        def markers = new ResolverMarkers(['mutation', 'query'], null, [
                new ResolverMarkers.ContractMethod(['query'], null, 'book', 1),
                new ResolverMarkers.ContractMethod(['mutation'], null, 'book', 2),
                new ResolverMarkers.ContractMethod([], Book.name, 'title', 1)])

        expect:
        markers.admits('book', 1)
        markers.admits('book', 2)
        !markers.admits('book', 3)
        !markers.admits('helper', 1)
        markers.operationsOf('book', 1) == ['query']
        markers.operationsOf('book', 2) == ['mutation']
        markers.modelsOf('title', 1) == [Book.name]
        markers.modelsOf('book', 1) == []
        ResolverMarkers.ContractMethod.decode(markers.contractMethods()[2].encode()) == markers.contractMethods()[2]
    }

    void "a method of a mixed bean is a candidate on the side of the contract that declares it"() {
        given:
        def markers = new ResolverMarkers(['query'], null, [
                new ResolverMarkers.ContractMethod(['query'], null, 'book', 1),
                new ResolverMarkers.ContractMethod([], Book.name, 'summary', 1),
                new ResolverMarkers.ContractMethod(['query'], Book.name, 'both', 1)])

        expect:
        markers.admitsRoot('book', 1)
        !markers.admitsType('book', 1)
        !markers.admitsRoot('summary', 1)
        markers.admitsType('summary', 1)
        markers.admitsRoot('both', 1)
        markers.admitsType('both', 1)
        !markers.admitsRoot('helper', 1)
        !markers.admitsType('helper', 1)
        ResolverMarkers.NONE.admitsRoot('any', 0)
        ResolverMarkers.NONE.admitsType('any', 0)
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class BookQuery implements BookQueryContract {

        @Override
        Book book(String id) {
            return new Book(id: id, title: "Title " + id)
        }

        String helper() {
            return 'not a field'
        }

        @GraphQLIgnore
        String ignored() {
            return 'ignored'
        }
    }

    static interface BookQueryContract extends QueryResolver {
        Book book(String id)
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class BookResolver implements BookResolverContract {

        @Override
        String summary(Book book) {
            return "Summary of " + book.title
        }

        String helper(Book book) {
            return 'not a field'
        }
    }

    static interface BookResolverContract extends TypeResolver<Book> {
        String summary(Book book)
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class StockQuery implements QueryResolver {
        String stock() {
            return 'queried'
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class StockMutation implements MutationResolver {
        String stock() {
            return 'mutated'
        }
    }

    // no scope annotation, so no bean, whatever the marker says
    @Requires(property = 'spec.name', value = SPEC_NAME)
    static class UnscopedBookQuery implements BookQueryContract {
        @Override
        Book book(String id) {
            return new Book(id: id, title: 'unscoped')
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    static class UnscopedBookResolver implements BookResolverContract {
        @Override
        String summary(Book book) {
            return 'unscoped'
        }
    }

    @GraphQLType
    static class Book {
        String id
        String title
    }
}
