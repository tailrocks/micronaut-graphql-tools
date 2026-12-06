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
package example.smoke

import example.client.ExampleClient
import example.client.ExampleClient.AuthPayload
import example.client.ExampleClient.OperationError
import example.client.ExampleClient.Partial
import example.client.ExampleClient.Profile
import example.client.ExampleClient.ProfileName
import example.client.ExampleClient.SecurityError
import example.client.ExampleClient.SignUpInput
import example.client.ExampleClient.ValidationError
import example.client.ExampleClient.ValidationErrorCode
import example.client.ServiceClient
import example.codegen.LocaleTagCodec
import example.codegen.current.GeneratedClient
import example.codegen.current.model.RecentBooks
import example.codegen.current.model.RecentBooksVariables
import example.codegen.current.model.SignInSignInErrorSecurityError
import example.codegen.legacy.model.BookFormat
import example.codegen.legacy.model.BookFormatInput
import example.codegen.legacy.model.EchoFormatQuery
import example.codegen.legacy.model.EchoLocaleQuery
import example.codegen.legacy.model.EchoLocalesQuery
import example.codegen.legacy.model.FragmentBooksQuery
import example.codegen.legacy.model.LocaleWire
import example.codegen.legacy.model.PartialQuery
import example.codegen.legacy.model.RecentBooksQuery
import example.codegen.legacy.model.SignInMutation
import example.codegen.legacy.model.SignUpInput as LegacySignUpInput
import example.codegen.legacy.model.SignUpMutation
import example.codegen.legacy.model.ValidationErrorCode as LegacyValidationErrorCode
import example.codegen.older.model.SignInSignIn as OlderSignInPayload
import example.codegen.older.model.SignInSignInErrorOther
import example.codegen.older.model.SignUpSignUp as OlderSignUpPayload
import example.codegen.older.model.SignUpSignUpErrorValidationError as OlderValidationError
import example.codegen.older.model.ValidationErrorCode as OlderValidationErrorCode
import groovy.transform.CompileStatic
import reactor.core.publisher.Flux
import io.micronaut.graphql.tools.client.GraphQLWebSocketClient
import groovy.transform.Canonical
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import io.micronaut.graphql.tools.client.GraphQLError
import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionRejectedException
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException
import io.micronaut.graphql.tools.client.internal.GeneratorVersionGuard
import io.micronaut.http.MutableHttpRequest
import io.micronaut.graphql.tools.micrometer.GraphQLMetrics
import io.micronaut.serde.annotation.Serdeable
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.trace.data.SpanData
import jakarta.inject.Singleton

import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

/**
 * The scenarios of the native client smoke test: the query, mutation, union, error and scalar cases of the client tests, on the
 * declarative clients of the `serdeTest` source set and on the low-level client.
 */
@CompileStatic
@Singleton
class SmokeScenarios {

    @Serdeable
    @Canonical
    static class Found {
        String username
        String fullName
    }

    @Serdeable
    @Canonical
    static class Ticks {
        int ticks
    }

    @Serdeable
    @Canonical
    static class Search {
        List<Found> searchProfile
    }

    private final ExampleClient client
    private final ServiceClient service
    private final GeneratedClient generated
    private final GraphQLHttpClient lowLevel
    private final GraphQLHttpClient cookieClient
    private final GraphQLWebSocketClient subscriptions
    private final GeneratorVersionGuard guard
    private final LocaleWire generatedCodec
    private final MeterRegistry meterRegistry
    private final InMemorySpanExporter spanExporter
    private int scenarios

    SmokeScenarios(ExampleClient client, ServiceClient service, GeneratedClient generated,
                   @GraphQLClient('example') GraphQLHttpClient lowLevel, @GraphQLClient('cookie-limits') GraphQLHttpClient cookieClient,
                   @GraphQLClient(id = 'example', webSocketEndpoint = '/smoke-subscriptions') GraphQLWebSocketClient subscriptions,
                   GeneratorVersionGuard guard, LocaleWire generatedCodec, MeterRegistry meterRegistry,
                   InMemorySpanExporter spanExporter) {
        this.guard = guard
        this.generatedCodec = generatedCodec
        this.generated = generated
        this.client = client
        this.service = service
        this.lowLevel = lowLevel
        this.meterRegistry = meterRegistry
        this.spanExporter = spanExporter
        this.cookieClient = cookieClient
        this.subscriptions = subscriptions
    }

    int run() {
        payloadMethod()
        envelopeMethod()
        mutationWithInput()
        unionResult()
        fragmentOperation()
        scalarRoundTrip()
        partialDataWithError()
        serviceClientParameters()
        typedLowLevelQuery()
        dynamicLowLevelQuery()
        generatorVersionCheck()
        generatedModels()
        legacyStyle()
        subscription()
        scenarios
    }

    private void subscription() {
        scenario('a subscription over graphql-transport-ws: the connection payload, the streamed results and the completion')
        GraphQLRequest<Ticks> request = GraphQLRequest.builder(Ticks)
                .document('subscription Ticks { ticks }')
                .operationName('Ticks')
                .build()
        List<GraphQLResponse<Ticks>> results = Flux.from(subscriptions.subscribe(request, ['token': 'secret'] as Map<String, Object>))
                .collectList().block(Duration.ofSeconds(30))
        List<Integer> streamed = new ArrayList<>()
        for (GraphQLResponse<Ticks> result : results) {
            streamed.add(result.data().ticks)
        }
        expect('the streamed results', streamed, [1, 2, 3])
        try {
            Flux.from(subscriptions.subscribe(request, ['token': 'wrong'] as Map<String, Object>)).blockLast(Duration.ofSeconds(30))
            throw new IllegalStateException('a rejected connection streamed without an error')
        } catch (GraphQLConnectionRejectedException rejected) {
            expect('the close code of a rejection', rejected.closeCode, 4403)
        }
    }

    private void generatedModels() {
        scenario('the generated models: variables with three presence states, a descriptor and unknown values')
        expect('omitted variable', generated.recentBooks(InputValue.<Integer> omitted()).size(), 3)
        expect('explicit null variable', generated.recentBooks(InputValue.<Integer> nullValue()).size(), 5)
        expect('present variable', generated.recentBooks(InputValue.of(2)).size(), 2)
        expect('generated interface', generated.searchProfile('bob', InputValue.<Integer> omitted())*.username(), ['bob'])
        expect('a known union member', generated.signIn('test', 'wrong').error() instanceof SignInSignInErrorSecurityError, true)
        GraphQLResponse<List<example.codegen.current.model.RecentBooksRecentBooks>> byDescriptor =
                lowLevel.executeBlocking(new RecentBooks(new RecentBooksVariables(InputValue.of(1))))
        expect('descriptor', byDescriptor.dataOrThrow().size(), 1)
        GraphQLResponse<OlderSignUpPayload> signUp = lowLevel.executeBlocking(new example.codegen.older.model.SignUp(
                new example.codegen.older.model.SignUpVariables(new example.codegen.older.model.SignUpInput('test', 'secret', 'Test', 'Test'))))
        expect('unknown enum value is the default constant', ((OlderValidationError) signUp.dataOrThrow().error()).validationCode(),
                OlderValidationErrorCode.UNKNOWN__)
        GraphQLResponse<OlderSignInPayload> signIn = lowLevel.executeBlocking(new example.codegen.older.model.SignIn(
                new example.codegen.older.model.SignInVariables('test', 'wrong')))
        expect('unknown typename is the other record', signIn.dataOrThrow().error() instanceof SignInSignInErrorOther, true)
        expect('unknown typename is kept', ((SignInSignInErrorOther) signIn.dataOrThrow().error()).__typename(), 'SecurityError')
    }

    private void legacyStyle() {
        scenario('the legacy style: builders, accessors, a union member, fragments, the envelope and a scalar codec')
        GraphQLResponse<SignUpMutation.Data> signUp = lowLevel.executeBlocking(SignUpMutation.builder()
                .input(LegacySignUpInput.builder().username('test').password('secret').firstName('Test').lastName('User').build())
                .build())
        expect('a builder and a union member', signUp.data.signUp().error() instanceof SignUpMutation.AsValidationError, true)
        expect('an enum of a member', ((SignUpMutation.AsValidationError) signUp.data.signUp().error()).validationCode(),
                LegacyValidationErrorCode.DUPLICATE)
        expect('the errors of a clean response', signUp.getErrors(), null)
        expect('omitted', lowLevel.executeBlocking(RecentBooksQuery.builder().build()).dataOrThrow().recentBooks().size(), 3)
        expect('null', lowLevel.executeBlocking(RecentBooksQuery.builder().limit(null).build()).dataOrThrow().recentBooks().size(), 5)
        expect('present', lowLevel.executeBlocking(RecentBooksQuery.builder().limit(2).build()).dataOrThrow().recentBooks().size(), 2)
        SignInMutation.Error error = lowLevel.executeBlocking(SignInMutation.builder().username('test').password('wrong').build())
                .dataOrThrow().signIn().error()
        expect('a security error', ((SignInMutation.AsSecurityError) error).securityCode().rawValue(), 'INCORRECT_CREDENTIALS')
        FragmentBooksQuery.AllBook book = lowLevel.executeBlocking(FragmentBooksQuery.builder().build()).dataOrThrow().allBooks().first()
        expect('fragments', book.fragments().bookBasics().title(), book.title())
        GraphQLResponse<PartialQuery.Data> partial = lowLevel.executeBlocking(PartialQuery.builder().build())
        expect('partial data: errors', partial.getErrors().first().path(), ['unreliable'] as List<Object>)
        expect('partial data: null field', partial.data.unreliable(), null)
        Locale tag = Locale.forLanguageTag('pt-BR')
        expect('a scalar codec of the build', lowLevel.executeBlocking(EchoLocaleQuery.builder().tag(tag).build()).dataOrThrow().echoLocale(), tag)
        List<Locale> tags = [tag, Locale.forLanguageTag('en-US')]
        expect('a scalar codec of the build reads a list root', lowLevel.executeBlocking(EchoLocalesQuery.builder().tags(tags).build()).dataOrThrow().echoLocales(), tags)
        expect('the generated codec extends the class of the build', generatedCodec instanceof LocaleTagCodec, true)
        BookFormatInput input = BookFormatInput.builder().format('DIGITAL').build()
        EchoFormatQuery.Data formats = lowLevel.executeBlocking(EchoFormatQuery.builder().input(input).build()).dataOrThrow()
        expect('a lowercase fragment reads the enum', formats.fragments().formatFields().echoBookFormat(), BookFormat.DIGITAL)
    }

    private void generatorVersionCheck() {
        scenario('the version of the generated code is checked at startup')
        expect('the stamp is read', guard.findings*.generator(), ['0.1.0'])
        expect('the stamp is of another minor version', guard.findings*.compatibility(), [GeneratorVersionGuard.Compatibility.LINE_DIFFERENT])
        String message = null
        try {
            ApplicationContext.run(['micronaut.graphql.tools.client.version-check': 'FAIL'] as Map<String, Object>).close()
        } catch (Exception failure) {
            message = failure.message
        }
        expect('the fail mode stops the startup', message != null && message.contains('0.1.0'), true)
    }

    private void payloadMethod() {
        scenario('a payload method returns the root field')
        expect('a payload method', client.profiles('bob', null), [new Profile('bob', 'Bob Di')])
    }

    private void envelopeMethod() {
        scenario('an envelope method returns the response')
        GraphQLResponse<List<ExampleClient.Book>> response = client.allBooks()
        expect('an envelope method: errors', response.errors().empty, true)
        expect('an envelope method: books', response.data().size(), 5)
        expect('an envelope method: status', response.httpResponse().code(), 200)
        expect('an envelope method: first book', response.data().first().id, 'ab')
    }

    private void mutationWithInput() {
        scenario('a mutation takes an input type')
        GraphQLResponse<AuthPayload> response = client.signUp(new SignUpInput('mary', 'secret', 'Mary', 'Jones'))
        expect('a mutation: user', response.data().data.username, 'mary')
        expect('a mutation: error', response.data().error, null)
    }

    private void unionResult() {
        scenario('a union is read into a sealed result')
        OperationError missing = client.signIn('unknown', 'x').data().error
        expect('a union: member', missing instanceof ValidationError, true)
        expect('a union: message', ((ValidationError) missing).message, 'User unknown not found.')
        expect('a union: code', ((ValidationError) missing).validationCode, ValidationErrorCode.NOT_FOUND)
        OperationError wrong = client.signIn('test', 'xyz').data().error
        expect('a union: other member', wrong instanceof SecurityError, true)
        expect('a union: other message', ((SecurityError) wrong).message, 'Password is incorrect.')
    }

    private void fragmentOperation() {
        scenario('a fragment of the client directory is part of the operation')
        expect('a fragment of the client directory', client.profileNames('bob'), [new ProfileName('bob')])
    }

    private void scalarRoundTrip() {
        scenario('java.time and Long round trip')
        expect('an Instant', client.echoInstant(Instant.parse('2026-12-24T10:15:30Z')), Instant.parse('2026-12-24T10:16:30Z'))
        expect('a Long beyond the double range', client.echoLong(9007199254740993L), 9007199254740993L)
    }

    private void partialDataWithError() {
        scenario('an error keeps the partial data')
        GraphQLResponse<Partial> response = client.partial()
        GraphQLError error = response.getErrors().first()
        expect('error message', error.getMessage(), 'Internal server error')
        expect('error path', error.getPath(), ['unreliable'] as List<Object>)
        expect('error code', error.getExtensions().get('code'), 'INTERNAL_ERROR')
        GraphQLError.Location location = error.getLocations().first()
        expect('error line', location.getLine(), 1)
        expect('error column', location.getColumn() > 0, true)
        expect('partial data: introduced', response.data().introduced, 'introduced introduced')
        expect('partial data: null field', response.data().unreliable, null)
        GraphQLErrorsException failure = null
        try {
            response.dataOrThrow()
        } catch (GraphQLErrorsException expected) {
            failure = expected
        }
        expect('partial data: exception', failure != null, true)
        expect('partial data: exception data', ((Partial) failure.response.data()).introduced, 'introduced introduced')
    }

    private void serviceClientParameters() {
        scenario('header and cookie parameters of a service client')
        expect('a header parameter', service.viewer('bob'), new ServiceClient.Viewer('bob'))
        expect('a header parameter left out', service.viewer(null), null)
        expect('a cookie parameter', service.viewerOfSession('abc'), null)
    }

    private void typedLowLevelQuery() {
        scenario('a typed query decodes the data')
        GraphQLRequest<Search> request = GraphQLRequest.builder(Search)
                .document('query Find($contains: String!) { searchProfile(contains: $contains) { username fullName } }')
                .operationName('Find')
                .variable('contains', 'bob')
                .build()
        spanExporter.reset()
        GraphQLResponse<Search> response = lowLevel.executeBlocking(request)
        expect('a typed query', response.dataOrThrow().searchProfile, [new Found('bob', 'Bob Di')])
        Timer timer = awaitClientTimer('Find')
        expect('the Find query has a client request timer', timer != null, true)
        expect('the Find query is counted once', timer.count(), 1L)
        SpanData span = awaitClientSpan('Find')
        expect('the Find query has an outbound HTTP client span', span.kind, SpanKind.CLIENT)
        expect('the Find span has its operation name', span.attributes.get(AttributeKey.stringKey('graphql.operation.name')), 'Find')
        expect('the Find span has its operation type', span.attributes.get(AttributeKey.stringKey('graphql.operation.type')), 'query')
    }

    private void dynamicLowLevelQuery() {
        scenario('a dynamic query decodes a map')
        GraphQLResponse<Map<String, Object>> response = lowLevel.executeBlocking(
                GraphQLRequest.builder().document('{ searchProfile(contains: "bob") { username } }').build())
        Map<String, Object> data = response.dataOrThrow()
        List<Object> found = (List<Object>) data.get('searchProfile')
        expect('a dynamic query', ((Map<String, Object>) found.first()).get('username'), 'bob')

        GraphQLSession session = cookieClient.newSession()
        GraphQLRequest<Map<String, Object>> cookie = GraphQLRequest.builder().document('{ cookie }').build()
        session.executeBlocking(cookie, new CookieHeader('a=1'))
        session.executeBlocking(cookie, new CookieHeader('b=2'))
        session.executeBlocking(cookie, new CookieHeader('big=12345'))
        Map<String, Object> beforeEviction = session.executeBlocking(cookie, new CookieHeader('c=3')).dataOrThrow()
        expect('an oversized cookie leaves existing cookies intact', beforeEviction.get('cookie'), 'a=1; b=2')
        expect('a new cookie evicts the oldest', session.executeBlocking(cookie).dataOrThrow().get('cookie'), 'b=2; c=3')
    }

    private void scenario(String name) {
        scenarios++
        System.out.println("scenario " + scenarios + ": " + name)
    }

    private Timer awaitClientTimer(String operationName) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadline) {
            Timer timer = meterRegistry.find(GraphQLMetrics.CLIENT_REQUEST_TIMER)
                    .tags(GraphQLMetrics.OPERATION_TAG, operationName, GraphQLMetrics.OPERATION_TYPE_TAG, 'query',
                            GraphQLMetrics.OUTCOME_TAG, GraphQLMetrics.SUCCESS)
                    .timer()
            if (timer != null && timer.count() > 0) {
                return timer
            }
            pauseBeforeRetry()
        }
        throw new IllegalStateException("Timed out waiting for the client request timer for ${operationName}")
    }

    private SpanData awaitClientSpan(String operationName) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadline) {
            for (SpanData span : spanExporter.finishedSpanItems) {
                if (span.kind == SpanKind.CLIENT &&
                        span.attributes.get(AttributeKey.stringKey('graphql.operation.name')) == operationName) {
                    return span
                }
            }
            pauseBeforeRetry()
        }
        throw new IllegalStateException("Timed out waiting for the outbound client span for ${operationName}")
    }

    private void pauseBeforeRetry() {
        try {
            Thread.sleep(10L)
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt()
            throw new IllegalStateException('Interrupted while waiting for client observability', failure)
        }
    }

    private void expect(String scenario, Object actual, Object expected) {
        if (!Objects.equals(actual, expected)) {
            throw new IllegalStateException("${scenario}: expected <${expected}> but was <${actual}>")
        }
    }

    private static final class CookieHeader implements Consumer<MutableHttpRequest<?>> {
        private final String value

        CookieHeader(String value) {
            this.value = value
        }

        @Override
        void accept(MutableHttpRequest<?> request) {
            request.header('X-Test-Set-Cookie', value)
        }
    }
}
