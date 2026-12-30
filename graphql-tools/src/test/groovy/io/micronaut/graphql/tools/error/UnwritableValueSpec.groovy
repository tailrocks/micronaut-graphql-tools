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
import graphql.GraphQL
import graphql.GraphQLContext
import graphql.ExecutionResultImpl
import graphql.GraphQLError
import graphql.GraphqlErrorBuilder
import graphql.GraphqlErrorException
import graphql.SerializationError
import graphql.execution.AbortExecutionException
import graphql.execution.CoercedVariables
import graphql.execution.DataFetcherResult
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters
import graphql.language.StringValue
import graphql.language.SourceLocation
import graphql.language.Value
import graphql.schema.Coercing
import graphql.schema.CoercingParseLiteralException
import graphql.schema.CoercingParseValueException
import graphql.schema.CoercingSerializeException
import graphql.schema.GraphQLScalarType
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import org.slf4j.LoggerFactory
import reactor.core.publisher.Flux

import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger

/**
 * A value that the type of its field cannot write fails the field with an error that does not show the value.
 */
class UnwritableValueSpec extends AbstractSpec {

    static final String SPEC = 'UnwritableValueSpec'
    static final String OWN_ENGINE = 'UnwritableValueSpec.ownEngine'
    static final String VALUE = 'held-back-value'

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  mutation: Mutation
  subscription: Subscription
}

type Query {
  shade: Shade
  shades: [Shade]
  strictShade: Shade!
  ticket: Ticket
  own: String
  stamp(kind: String!): Stamp
  stampLater(kind: String!): Stamp
  stamps(kind: String!): [Stamp]
  stamped(at: Stamp!): String
  manyShades: [Shade]
  envelope(kind: String!): Envelope
}

type Mutation {
  stampNow(kind: String!): Stamp
}

type Subscription {
  shadeEvents: Shade
  stampEvents(kind: String!): Stamp
  envelopes(kind: String!): Envelope
}

type Envelope {
  later: Stamp
}

enum Shade {
  LIGHT
  DARK
}

scalar Ticket

scalar Stamp
"""

    static final String NO_PATH = "Can't serialize a value: the value could not be written as the type of the field"
    static final AtomicInteger LATE = new AtomicInteger()

    static final List<List<GraphQLError>> SEEN = []
    static final List<ExecutionResult> BUILT = []

    ListAppender<ILoggingEvent> appender
    Level level

    void setup() {
        SEEN.clear()
        BUILT.clear()
        LATE.set(0)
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

    private static String safeMessage(String path) {
        "Can't serialize value (${path}) : the value could not be written as the type of the field"
    }

    void "#query answers with errors that name the field and hold no value"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke(query)

        then:
        result.errors*.message == paths.collect { safeMessage(it) }
        result.errors.every { it.errorType.toString() == 'DataFetchingException' }
        !String.valueOf(result.toSpecification()).contains(VALUE)

        where:
        query          | paths
        '{ shade }'    | ['/shade']
        '{ shades }'   | ['/shades[0]', '/shades[1]']
        '{ ticket }'   | ['/ticket']
    }

    void "the error keeps its path and location and drops the extensions of the coercing"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def error = invoke('{ ticket }').errors[0]

        then:
        error.path == ['ticket']
        error.locations == [new SourceLocation(7, 9)]
        !error.extensions
    }

    void "a non-null field takes the data with it, and its error holds no value"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke('{ strictShade }')

        then:
        result.data == null
        result.errors*.message == [safeMessage('/strictShade')]
        !String.valueOf(result.toSpecification()).contains(VALUE)
    }

    void "each event of a subscription is answered the same way"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke('subscription { shadeEvents }')
        List<ExecutionResult> events = Flux.from(result.data as Publisher<ExecutionResult>).collectList().block(INVOKE_TIMEOUT)

        then:
        events*.errors*.message == [[safeMessage('/shadeEvents')], [safeMessage('/shadeEvents')]]
        !String.valueOf(events*.toSpecification()).contains(VALUE)
    }

    void "a GraphQLErrorsCustomizer gets the error that holds no value and finds the original as its cause"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        invoke('{ ticket }')
        def error = SEEN[0][0]

        then:
        error instanceof SerializationError
        error.message == safeMessage('/ticket')
        def cause = (error as SerializationError).exception.cause
        cause instanceof CoercingSerializeException
        cause.message == "not a ticket: ${VALUE}"
        (cause as CoercingSerializeException).extensions == [value: VALUE]
    }

    void "an error that a resolver wrote itself stays as it is"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke('{ own }')

        then:
        result.errors*.message == ["written by the resolver: ${VALUE}".toString()]
        result.errors[0].extensions == [kind: 'own']
    }

    void "the path is logged, and the value only at debug"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        invoke('{ ticket }')

        then:
        appender.list.any { it.level == Level.ERROR && it.formattedMessage.contains('/ticket') }
        appender.list.findAll { it.level.isGreaterOrEqual(Level.INFO) }.every {
            !it.formattedMessage.contains(VALUE) && it.throwableProxy == null
        }
        appender.list.any { it.level == Level.DEBUG && (it.formattedMessage.contains(VALUE) || it.throwableProxy?.message?.contains(VALUE)) }
    }

    void "a GraphQL bean of the application is covered too"() {
        given:
        startContext(null, OWN_ENGINE)

        when:
        def result = invoke('{ shade }')

        then:
        result.errors*.message == [safeMessage('/shade')]
    }

    void "a result without errors is the one that graphql-java built"() {
        given:
        startContext(SCHEMA, OWN_ENGINE)

        when:
        def result = invoke('{ fine }')

        then:
        result.errors.empty
        result.data == [fine: 'LIGHT']
    }

    void "#operation with a scalar that throws #kind while it writes is answered without the value"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke(operation.replace('KIND', kind))

        then:
        result.errors*.message == [NO_PATH]
        result.errors[0].errorType.toString() == 'DataFetchingException'
        !String.valueOf(result.toSpecification()).contains(VALUE)

        where:
        [operation, kind] << [['{ stamp(kind: "KIND") }', '{ stampLater(kind: "KIND") }', '{ stamps(kind: "KIND") }',
                               'mutation { stampNow(kind: "KIND") }'],
                              ['parse-value', 'parse-literal', 'own-error', 'abort']].combinations()
    }

    void "an input that the scalar refuses keeps the message of the coercion: #operation"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke(operation, variables)

        then:
        result.errors.size() == 1
        result.errors[0].message.contains(message)

        where:
        operation                                                  | variables       | message
        '{ stamped(at: "value-x") }'                               | [:]             | 'refused value-x'
        '{ stamped(at: "literal-x") }'                             | [:]             | 'refused literal-x'
        '{ stamped(at: "serialize-x") }'                           | [:]             | 'refused serialize-x'
        'query($at: Stamp!) { stamped(at: $at) }'                  | [at: 'value-x'] | 'refused value-x'
        'query($at: Stamp = "value-x") { stamped(at: $at) }'       | [:]             | 'refused value-x'
        // accepted by the validation and refused when the field runs: the library words that one itself
        '{ stamped(at: "late-x") }'                                | [:]             | 'Invalid value for argument Query.stamped(at)'
    }

    void "a customizer finds the exception of a scalar that failed that way as the cause"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        invoke('{ stamp(kind: "parse-value") }')
        def error = SEEN[0][0]

        then:
        error instanceof GraphqlErrorException
        (error as GraphqlErrorException).cause instanceof CoercingParseValueException
        (error as GraphqlErrorException).cause.message == "no stamp: ${VALUE}"
    }

    void "a scalar that failed that way is one ERROR line without the value"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        invoke('{ stamp(kind: "parse-value") }')

        then:
        appender.list.count { it.level == Level.ERROR } == 1
        appender.list.findAll { it.level.isGreaterOrEqual(Level.INFO) }.every {
            !it.formattedMessage.contains(VALUE) && it.throwableProxy == null
        }
        appender.list.any { it.level == Level.DEBUG && it.throwableProxy?.message?.contains(VALUE) }
    }

    void "a subscription event of a scalar that failed that way ends the events with an error without the value"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke('subscription { stampEvents(kind: "parse-value") }')
        Flux.from(result.data as Publisher<ExecutionResult>).collectList().block(INVOKE_TIMEOUT)

        then:
        def failure = thrown(Exception)
        failure.message == NO_PATH
    }

    void "a subscription event whose value is written later ends the events with an error without the value: #kind"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke("subscription { envelopes(kind: \"${kind}\") { later } }")
        // graphql-java ends the events with the exception, or puts the abort into the result of the event; graphql-java 26
        // drops the abort of a later value itself and answers the event with null and no error
        def messages = Flux.from(result.data as Publisher<ExecutionResult>)
                .flatMapIterable { it.errors*.message }
                .onErrorResume { Flux.just(it.message) }
                .collectList().block(INVOKE_TIMEOUT)

        then:
        messages == [NO_PATH] || (kind == 'abort' && messages == [])
        appender.list.findAll { it.level.isGreaterOrEqual(Level.INFO) }.every {
            !it.formattedMessage.contains(VALUE) && it.throwableProxy == null
        }
        messages.empty || appender.list.any { it.level == Level.DEBUG && it.throwableProxy?.message?.contains(VALUE) }

        where:
        kind << ['parse-value', 'abort']
    }

    void "an AbortExecutionException that ends an execution for another reason stays as it is"() {
        given:
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.protection.max-depth': 1])

        when:
        def result = invoke('{ envelope(kind: "fine") { later } }')

        then:
        result.errors.size() == 1
        result.errors[0] instanceof AbortExecutionException
        result.errors[0].message == 'maximum query depth exceeded 2 > 1'
    }

    void "many unwritable values of one result are one ERROR line, and each path at debug"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke('{ manyShades }')

        then:
        result.errors.size() == 1000
        def errorLines = appender.list.findAll { it.level == Level.ERROR }
        errorLines.size() == 1
        errorLines[0].formattedMessage.contains('1000')
        errorLines[0].formattedMessage.contains('/manyShades[0]')
        appender.list.count { it.level == Level.DEBUG && it.formattedMessage.contains('/manyShades[') } >= 1000
    }

    void "a result with nothing to replace is passed on as graphql-java built it: #operation"() {
        given:
        startContext(SCHEMA, SPEC, ['test.result': 'as-built'])

        when:
        def result = invoke(operation)

        then:
        result.is(BUILT.last())

        where:
        operation << ['{ own }', '{ stamp(kind: "fine") }']
    }

    void "a result whose list of errors is null is answered, as the instance that it was"() {
        given:
        startContext(SCHEMA, SPEC, ['test.result': 'null-errors'])

        when:
        def result = invoke('{ own }')

        then:
        result.data == [own: 'replaced']
        result.is(BUILT.last())
    }

    void "an event whose list of errors is null is passed on"() {
        given:
        startContext(SCHEMA, SPEC, ['test.result': 'null-error-events'])

        when:
        def result = invoke('subscription { stampEvents(kind: "fine") }')
        List<ExecutionResult> events = Flux.from(result.data as Publisher<ExecutionResult>).collectList().block(INVOKE_TIMEOUT)

        then:
        events*.data == [[stampEvents: 'fine']]
        events[0] instanceof NullErrors
    }

    void "a result that fails in the step of the invocation still answers the request"() {
        given:
        startContext(SCHEMA, SPEC, ['test.result': 'throwing-errors'])

        when:
        invoke('{ own }')

        then:
        def failure = thrown(RuntimeException)
        !failure.message.contains('Timeout')
        failure.message.contains('broken result')
    }

    static class NullErrors extends ExecutionResultImpl {
        NullErrors(Object data) {
            super(data, [])
        }

        @Override
        List<GraphQLError> getErrors() { null }
    }

    static class ThrowingErrors extends ExecutionResultImpl {
        ThrowingErrors() {
            super(null, [])
        }

        @Override
        List<GraphQLError> getErrors() { throw new IllegalStateException('broken result') }
    }

    static class OwnError extends RuntimeException implements GraphQLError {
        OwnError(String message) {
            super(message)
        }

        @Override
        List<SourceLocation> getLocations() { null }

        @Override
        graphql.ErrorClassification getErrorType() { graphql.ErrorType.DataFetchingException }
    }

    static class Stamp {
        final String text

        Stamp(String text) {
            this.text = text
        }
    }

    static class StampCoercing implements Coercing<Object, Object> {
        @Override
        Object serialize(Object value, GraphQLContext context, Locale locale) {
            String message = "no stamp: ${VALUE}"
            switch ((value as Stamp).text) {
                case 'parse-value': throw new CoercingParseValueException(message)
                case 'parse-literal': throw new CoercingParseLiteralException(message)
                case 'own-error': throw new OwnError(message)
                case 'abort': throw new AbortExecutionException(message)
                default: return (value as Stamp).text
            }
        }

        @Override
        Object parseValue(Object input, GraphQLContext context, Locale locale) {
            read(input as String)
        }

        @Override
        Object parseLiteral(Value<?> input, CoercedVariables variables, GraphQLContext context, Locale locale) {
            read((input as StringValue).value)
        }

        private static Stamp read(String text) {
            String message = "refused ${text}"
            if (text.startsWith('value-')) {
                throw new CoercingParseValueException(message)
            }
            if (text.startsWith('literal-')) {
                throw new CoercingParseLiteralException(message)
            }
            if (text.startsWith('serialize-')) {
                throw new CoercingSerializeException(message)
            }
            // accepted by the validation, refused when the field runs
            if (text.startsWith('late-') && LATE.incrementAndGet() > 1) {
                throw new CoercingParseValueException(message)
            }
            new Stamp(text)
        }
    }

    @Introspected
    static class Envelope {
        final String kind

        Envelope(String kind) {
            this.kind = kind
        }

        CompletableFuture<Stamp> getLater() {
            CompletableFuture.supplyAsync { new Stamp(kind) }
        }
    }

    /** Stands where an instrumentation of an application stands: it hands on the result of graphql-java, or one of its own. */
    @Singleton
    @Requires(property = 'test.result')
    @Requires(property = 'spec.name', value = SPEC)
    static class Results extends SimplePerformantInstrumentation {
        @io.micronaut.context.annotation.Value('${test.result}')
        String kind

        @Override
        CompletableFuture<ExecutionResult> instrumentExecutionResult(ExecutionResult result,
                InstrumentationExecutionParameters parameters, InstrumentationState state) {
            ExecutionResult handedOn = shape(result)
            BUILT << handedOn
            CompletableFuture.completedFuture(handedOn)
        }

        private ExecutionResult shape(ExecutionResult result) {
            switch (kind) {
                case 'null-errors':
                    return new NullErrors([own: 'replaced'])
                case 'throwing-errors':
                    return new ThrowingErrors()
                case 'null-error-events':
                    Object data = result.getData()
                    return data instanceof Publisher
                            ? new ExecutionResultImpl(Flux.from(data as Publisher<ExecutionResult>)
                                    .map { ExecutionResult event -> new NullErrors(event.getData()) as ExecutionResult }, [])
                            : result
                default:
                    return result
            }
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = 'spec.name', value = SPEC)
    static class Resolver {

        Shade shade() { Shade.UNLISTED }

        List<Shade> shades() { [Shade.UNLISTED, Shade.UNLISTED] }

        Shade strictShade() { Shade.UNLISTED }

        Ticket ticket() { new Ticket() }

        DataFetcherResult<String> own() {
            DataFetcherResult.<String> newResult()
                    .error(GraphqlErrorBuilder.newError().message("written by the resolver: ${VALUE}".toString())
                            .extensions([kind: 'own']).build())
                    .build()
        }

        Publisher<Shade> shadeEvents() { Flux.just(Shade.UNLISTED, Shade.UNLISTED) }

        Stamp stamp(String kind) { new Stamp(kind) }

        CompletableFuture<Stamp> stampLater(String kind) { CompletableFuture.supplyAsync { new Stamp(kind) } }

        List<Stamp> stamps(String kind) { [new Stamp(kind)] }

        Stamp stampNow(String kind) { new Stamp(kind) }

        Publisher<Stamp> stampEvents(String kind) { Flux.just(new Stamp(kind)) }

        String stamped(Stamp at) { at.text }

        List<Shade> manyShades() { [Shade.UNLISTED] * 1000 }

        Envelope envelope(String kind) { new Envelope(kind) }

        Publisher<Envelope> envelopes(String kind) { Flux.just(new Envelope(kind)) }
    }

    /** The schema has no value for {@code UNLISTED}, so a field cannot write it. */
    @Introspected
    static enum Shade {
        LIGHT, DARK, @GraphQLIgnore UNLISTED

        @Override
        String toString() { VALUE }
    }

    static class Ticket {
        @Override
        String toString() { VALUE }
    }

    @Factory
    @Requires(property = 'spec.name', value = SPEC)
    static class Scalars {

        @Singleton
        GraphQLScalarMapping ticket() {
            def type = GraphQLScalarType.newScalar().name('Ticket').coercing(new Coercing<Object, Object>() {
                @Override
                Object serialize(Object value, GraphQLContext context, Locale locale) {
                    throw CoercingSerializeException.newCoercingSerializeException()
                            .message("not a ticket: ${value}".toString())
                            .extensions([value: String.valueOf(value)])
                            .sourceLocation(new SourceLocation(7, 9))
                            .build()
                }

                @Override
                Object parseValue(Object value, GraphQLContext context, Locale locale) { value }

                @Override
                Object parseLiteral(Value<?> value, CoercedVariables variables, GraphQLContext context, Locale locale) { null }
            }).build()
            GraphQLScalarMapping.of(type, Ticket)
        }

        @Singleton
        GraphQLScalarMapping stamp() {
            GraphQLScalarMapping.of(GraphQLScalarType.newScalar().name('Stamp').coercing(new StampCoercing()).build(), Stamp)
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC)
    static class Recorder implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            SEEN << errors
            errors
        }
    }

    @Factory
    @Requires(property = 'spec.name', value = OWN_ENGINE)
    static class OwnEngine {

        @Singleton
        GraphQL graphQL() {
            def types = new SchemaParser().parse('type Query { shade: Shade fine: Shade } enum Shade { LIGHT DARK }')
            def wiring = RuntimeWiring.newRuntimeWiring()
                    .type('Query') { it.dataFetcher('shade') { VALUE }.dataFetcher('fine') { 'LIGHT' } }
                    .build()
            GraphQL.newGraphQL(new SchemaGenerator().makeExecutableSchema(types, wiring)).build()
        }
    }
}
