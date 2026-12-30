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
package io.micronaut.graphql.tools.error

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import graphql.ExecutionResult
import graphql.UnresolvedTypeError
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.context.annotation.Factory
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import org.slf4j.LoggerFactory
import reactor.core.publisher.Flux

/**
 * The error of an object whose GraphQL type cannot be resolved names the field, the type and the reason, and no class; the
 * classes are in the log.
 */
class UnresolvedTypeSpec extends AbstractSpec {

    static final String SPEC = 'UnresolvedTypeSpec'
    static final String REASON = 'The returned object is none of the object types of union SearchResult: Book, Movie.'

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  subscription: Subscription
}

type Query {
  one: SearchResult
  search: [SearchResult]
}

type Subscription {
  found: SearchResult
}

union SearchResult = Book | Movie

type Book {
  title: String
}

type Movie {
  title: String
}
"""

    ListAppender<ILoggingEvent> appender
    Level level

    void setup() {
        appender = new ListAppender<>()
        appender.start()
        def logger = libraryLogger()
        level = logger.level
        logger.level = Level.DEBUG
        logger.addAppender(appender)
    }

    void cleanup() {
        libraryLogger().detachAppender(appender)
        libraryLogger().level = level
    }

    private static Logger libraryLogger() {
        (Logger) LoggerFactory.getLogger('io.micronaut.graphql.tools')
    }

    private static String message(String path, String field) {
        "Can't resolve '${path}'. Abstract type 'SearchResult' must resolve to an Object type at runtime for field '${field}'. ${REASON}"
    }

    void "the client gets the field, the GraphQL type and the reason, without class names"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke('{ one { ... on Book { title } } }')

        then:
        result.errors*.message == [message('/one', 'Query.one')]
        result.errors[0] instanceof UnresolvedTypeError
        !String.valueOf(result.toSpecification()).contains(SPEC)
    }

    void "each event of a subscription is answered the same way"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke('subscription { found { ... on Book { title } } }')
        List<ExecutionResult> events = Flux.from(result.data as Publisher<ExecutionResult>).collectList().block(INVOKE_TIMEOUT)

        then:
        events*.errors*.message == [[message('/found', 'Subscription.found')]]
        appender.list.count { it.level == Level.ERROR && it.formattedMessage.contains(Stray.name) } == 1
    }

    void "the log has one ERROR line per result, with the number, the first path and the class, and each path at debug"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke('{ search { ... on Book { title } } }')

        then:
        result.errors.size() == 3
        def errorLines = appender.list.findAll { it.level == Level.ERROR }
        errorLines.size() == 1
        errorLines[0].formattedMessage.contains('3')
        errorLines[0].formattedMessage.contains('/search[0]')
        errorLines[0].formattedMessage.contains("The object of class ${Stray.name} is none of the object types of union SearchResult")
        (0..2).every { index ->
            appender.list.any { it.level == Level.DEBUG && it.formattedMessage.contains("/search[${index}]") && it.formattedMessage.contains(Stray.name) }
        }
    }

    interface Found {
    }

    @Introspected
    static class Book implements Found {
        String getTitle() { 'b' }
    }

    @Introspected
    static class Movie implements Found {
        String getTitle() { 'm' }
    }

    static class Stray implements Found {
    }

    @Factory
    @Requires(property = 'spec.name', value = SPEC)
    static class Members {

        @Singleton
        GraphQLSchemaMappingDictionaryCustomizer members() {
            return { dictionary -> dictionary.registerType('Book', Book).registerType('Movie', Movie) }
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = 'spec.name', value = SPEC)
    static class Resolver {

        Found one() { new Stray() }

        List<Found> search() { [new Stray(), new Stray(), new Stray()] }

        Publisher<Found> found() { Flux.just(new Stray()) }
    }
}
