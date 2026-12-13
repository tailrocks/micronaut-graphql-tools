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
package io.micronaut.graphql.tools.mapping.resolver.inherited

import io.micronaut.aop.Around
import io.micronaut.aop.InterceptorBean
import io.micronaut.aop.MethodInterceptor
import io.micronaut.aop.MethodInvocationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.binding.internal.meta.ResolverContracts
import io.micronaut.inject.BeanDefinition
import io.micronaut.graphql.tools.internal.model.GraphQLResolversRegistry
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language

import java.lang.annotation.ElementType
import java.lang.annotation.Retention
import java.lang.annotation.RetentionPolicy
import java.lang.annotation.Target
import java.util.concurrent.atomic.AtomicInteger
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.binding.BindingCode

class InheritedResolverSpec extends AbstractSpec {

    static final String SPEC_NAME = "InheritedResolverSpec"

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  book(id: ID!): Book
}

type Book {
  id: ID!
  title: String!
  summary: String!
}
"""

    void "a bean implementing annotated resolver interfaces binds without an annotation of its own"() {
        given:
        CountedInterceptor.CALLS.set(0)
        startContext(SCHEMA, SPEC_NAME)

        when:
        def result = executeQuery("""
{
    book(id: "1") {
        id
        title
        summary
    }
}
""")

        then:
        result.errors.isEmpty()
        result.data.book == [id: '1', title: 'Title 1', summary: 'Summary of Title 1']

        and: 'the @Around interceptor on the implementation still runs'
        CountedInterceptor.CALLS.get() == 2
    }

    @GraphQLRootResolver
    static interface BookQueryContract {
        Book book(String id)
    }

    @GraphQLTypeResolver(Book.class)
    static interface BookResolverContract {
        String summary(Book book)
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class BookQuery implements BookQueryContract {
        @Counted
        @Override
        Book book(String id) {
            return new Book(id: id, title: "Title " + id)
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class BookResolver implements BookResolverContract {
        @Counted
        @Override
        String summary(Book book) {
            return "Summary of " + book.title
        }
    }

    @GraphQLType
    static class Book {
        String id
        String title
    }

    @Requires(property = 'spec.name', pattern = SPEC_NAME + '.*')
    @Singleton
    @InterceptorBean(Counted)
    static class CountedInterceptor implements MethodInterceptor<Object, Object> {

        static final AtomicInteger CALLS = new AtomicInteger()

        @Override
        Object intercept(MethodInvocationContext<Object, Object> context) {
            CALLS.incrementAndGet()
            return context.proceed()
        }
    }

    static final String CONTRACTS_SPEC_NAME = "InheritedResolverSpec.contracts"

    @Language("GraphQL")
    static final String CONTRACTS_SCHEMA = """
schema {
  query: Query
}

type Query {
  book: Novel
}

type Novel {
  title: String
  author: Writer
  bookExtra: String
}

type Writer {
  name: String
  authorExtra: String
}
"""

    @GraphQLType
    static class Novel {
        String title
        Writer author
    }

    @GraphQLType
    static class Writer {
        String name
    }

    @Requires(property = 'spec.name', pattern = CONTRACTS_SPEC_NAME + '.*')
    @Singleton
    @GraphQLRootResolver
    static class ContractsQuery {
        Novel book() {
            return new Novel(title: 'T', author: new Writer(name: 'N'))
        }
    }

    @GraphQLTypeResolver(Novel.class)
    static interface NovelContract {
        String bookExtra(Novel novel)
    }

    @GraphQLTypeResolver(Writer.class)
    static interface WriterContract {
        String authorExtra(Writer writer)
    }

    @Requires(property = 'spec.name', value = CONTRACTS_SPEC_NAME)
    @Singleton
    static class BothResolvers implements NovelContract, WriterContract {
        @Override
        String bookExtra(Novel novel) {
            return 'b-' + novel.title
        }

        @Override
        String authorExtra(Writer writer) {
            return 'a-' + writer.name
        }
    }

    void "a bean that is a type resolver only through inheritance fails when its contract types cannot be read"() {
        given:
        startContext(CONTRACTS_SCHEMA, CONTRACTS_SPEC_NAME)
        applicationContext.getBean(GraphQLResolversRegistry).setTypeResolverContractReader { BeanDefinition<?> definition -> [:] }

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.TYPE_RESOLVER_CONTRACTS_NOT_FOUND
        e.cause.message == "[type-resolver-contracts-not-found] The bean ${BothResolvers.name} is a @GraphQLTypeResolver only through an inherited " +
                "annotation, but the build did not record its contracts. Add micronaut-graphql-tools-processor to the path that " +
                "your compiler reads Micronaut processors from (annotationProcessor for Java, ksp or kapt for Kotlin, " +
                "compileOnly for Groovy; the Set Up the Build guide page (src/main/docs/guide/compileTime/setup.adoc) shows the setting of each tool, and " +
                "micronaut.graphql.tools.processor.checks=false compiles without the checks and still records the " +
                "contracts), or annotate the bean class directly."
    }

    void "the build records the inherited contracts in the annotation metadata of the bean definition"() {
        given:
        startContext(CONTRACTS_SCHEMA, CONTRACTS_SPEC_NAME)
        def metadata = applicationContext.getBeanDefinition(BothResolvers).annotationMetadata

        expect:
        metadata.classValues(ResolverContracts, 'value').toList() == [Novel, Writer]
        metadata.stringValues(ResolverContracts, 'declaredBy').toList() == [NovelContract.name, WriterContract.name]
    }

    void "a bean with a single inherited contract fails loudly, naming the bean, when the contract types cannot be read"() {
        given:
        startContext(SCHEMA, SPEC_NAME)
        applicationContext.getBean(GraphQLResolversRegistry).setTypeResolverContractReader { BeanDefinition<?> definition -> [:] }

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.TYPE_RESOLVER_CONTRACTS_NOT_FOUND
        e.cause.beanType == BookResolver
        e.cause.message.contains(BookResolver.name)
        e.cause.message.contains('@GraphQLTypeResolver only through an inherited annotation')
    }

    void "a bean annotated directly that also inherits another contract fails loudly, naming the bean, when the contract types cannot be read"() {
        given:
        startContext(CONTRACTS_SCHEMA, CONTRACTS_SPEC_NAME + ".mixed")
        applicationContext.getBean(GraphQLResolversRegistry).setTypeResolverContractReader { BeanDefinition<?> definition -> [:] }

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.TYPE_RESOLVER_CONTRACTS_NOT_FOUND
        e.cause.beanType == MixedResolvers
        e.cause.message.contains(MixedResolvers.name)
        !e.cause.message.contains('annotate the bean class directly')
    }

    @Requires(property = 'spec.name', value = CONTRACTS_SPEC_NAME + ".mixed")
    @Singleton
    @GraphQLTypeResolver(Novel.class)
    static class MixedResolvers implements WriterContract {
        String bookExtra(Novel novel) {
            return 'extra'
        }

        String authorExtra(Writer writer) {
            return 'author'
        }
    }

    void "a bean annotated directly binds as before when the contract types cannot be read"() {
        given:
        CountedInterceptor.CALLS.set(0)
        startContext(SCHEMA, SPEC_NAME + ".direct")
        applicationContext.getBean(GraphQLResolversRegistry).setTypeResolverContractReader { BeanDefinition<?> definition -> [:] }

        when:
        def result = executeQuery('{ book(id: "3") { title summary } }')

        then:
        result.errors.isEmpty()
        result.data.book == [title: 'Title 3', summary: 'Direct summary of Title 3']
        CountedInterceptor.CALLS.get() == 1
    }

    @Requires(property = 'spec.name', value = SPEC_NAME + ".direct")
    @Singleton
    @GraphQLRootResolver
    static class DirectQuery {
        Book book(String id) {
            return new Book(id: id, title: "Title " + id)
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME + ".direct")
    @Singleton
    @GraphQLTypeResolver(Book.class)
    static class DirectBookResolver {
        @Counted
        String summary(Book book) {
            return "Direct summary of " + book.title
        }
    }

}

@Retention(RetentionPolicy.RUNTIME)
@Target([ElementType.METHOD])
@Around
@interface Counted {
}
