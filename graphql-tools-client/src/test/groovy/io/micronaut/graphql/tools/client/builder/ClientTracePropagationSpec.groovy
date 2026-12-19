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
package io.micronaut.graphql.tools.client.builder

import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.http.MutableHttpRequest
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.jdk.DefaultJdkHttpClient
import io.micronaut.serde.ObjectMapper
import io.opentelemetry.api.baggage.Baggage
import io.opentelemetry.api.baggage.BaggageBuilder
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanContext
import io.opentelemetry.api.trace.TraceFlags
import io.opentelemetry.api.trace.TraceState
import io.opentelemetry.context.Scope
import reactor.core.publisher.Mono
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BiFunction
import java.util.function.Consumer

/**
 * Trace propagation of a client from the builder: off unless asked, W3C trace context (`traceparent` and `tracestate`) of the span that
 * is current on the thread that makes the call, and baggage only through its own setting, on the Netty and the JDK transports, with and
 * without a session. An injected client is not touched by either setting.
 */
class ClientTracePropagationSpec extends Specification {

    static final String TRACE_ID = '4bf92f3577b34da6a3ce929d0e0e4736'
    static final String SPAN_ID = '00f067aa0ba902b7'
    static final String TRACEPARENT = "00-${TRACE_ID}-${SPAN_ID}-01".toString()

    @Shared @AutoCleanup ScriptedGraphQLServer server = new ScriptedGraphQLServer()
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run([
            'builder-parity.observer'              : 'true',
            'micronaut.http.services.scripted.url' : server.base(),
    ])
    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @Shared @AutoCleanup DefaultJdkHttpClient jdkTransport
    @Shared List<GraphQLHttpClient.Managed> clients = []

    def setupSpec() {
        jdkTransport = JdkTransports.create(context, server.base(), new DefaultHttpClientConfiguration())
    }

    def cleanupSpec() {
        clients*.close()
    }

    def setup() {
        server.requests().clear()
    }

    private GraphQLHttpClient.Builder builder(String transport) {
        def builder = GraphQLHttpClient.builder().endpoint(URI.create("${server.base()}/graphql")).objectMapper(mapper)
        transport == 'jdk' ? builder.httpClient(jdkTransport) : builder
    }

    private GraphQLHttpClient.Managed managed(GraphQLHttpClient.Builder builder) {
        GraphQLHttpClient.Managed client = builder.build()
        clients << client
        client
    }

    private static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().document('query Lookup { a }').operationName('Lookup').build()
    }

    private List<String> seen(String name) {
        server.last().get(name.toLowerCase(Locale.ROOT)) ?: []
    }

    private static SpanContext remoteSpan(String tracestate = null) {
        TraceState state = tracestate ? TraceState.builder().put('vendor', tracestate).build() : TraceState.default
        SpanContext.create(TRACE_ID, SPAN_ID, TraceFlags.sampled, state)
    }

    /** Runs the closure with the span current, and with the baggage when there is one, as the instrumented code of an application would. */
    private static <T> T inSpan(Map<String, String> baggage = [:], String tracestate = null, Closure<T> body) {
        Scope spanScope = Span.wrap(remoteSpan(tracestate)).makeCurrent()
        BaggageBuilder entries = Baggage.builder()
        baggage.each { name, value -> entries.put(name, value) }
        Scope baggageScope = entries.build().makeCurrent()
        try {
            return body()
        } finally {
            baggageScope.close()
            spanScope.close()
        }
    }

    void "a builder client sends no trace or baggage header by default, with an active span and baggage, on the #transport transport"() {
        given:
        def client = managed(builder(transport))
        def session = client.newSession()

        when:
        inSpan(['tenant': 'acme'], 'on') {
            client.executeBlocking(query())
        }
        def plain = server.last()
        inSpan(['tenant': 'acme'], 'on') {
            session.executeBlocking(query())
        }
        def withSession = server.last()

        then:
        [plain, withSession].every { !it.containsKey('traceparent') && !it.containsKey('tracestate') && !it.containsKey('baggage') }

        where:
        transport << ['netty', 'jdk']
    }

    void "turning both settings off explicitly sends neither header"() {
        given:
        def off = managed(builder('netty').propagateTraceContext(false).propagateBaggage(false))

        when:
        inSpan(['tenant': 'acme']) {
            off.executeBlocking(query())
        }

        then:
        seen('traceparent') == []
        seen('baggage') == []
    }

    void "with propagateTraceContext an active span sends traceparent and tracestate on the #variant call of the #transport transport"() {
        given:
        def client = managed(builder(transport).propagateTraceContext(true))

        when:
        inSpan([:], 'on') {
            switch (variant) {
                case 'blocking': client.executeBlocking(query()); break
                case 'async': client.executeAsync(query()).get(5, TimeUnit.SECONDS); break
                case 'reactive': Mono.from(client.execute(query())).block(); break
                case 'session': client.newSession().executeBlocking(query()); break
            }
        }

        then:
        server.requests().size() == 1
        seen('traceparent') == [TRACEPARENT]
        seen('tracestate') == ['vendor=on']
        seen('baggage') == []

        where:
        [transport, variant] << [['netty', 'jdk'], ['blocking', 'async', 'reactive', 'session']].combinations()
    }

    void "a span without a trace state sends traceparent and no tracestate"() {
        given:
        def client = managed(builder('netty').propagateTraceContext(true))

        when:
        inSpan {
            client.executeBlocking(query())
        }

        then:
        seen('traceparent') == [TRACEPARENT]
        seen('tracestate') == []
    }

    void "with propagateTraceContext and no active span the call carries no trace header and no new trace"() {
        given:
        def client = managed(builder(transport).propagateTraceContext(true))

        when:
        client.executeBlocking(query())
        def plain = server.last()
        client.newSession().executeBlocking(query())
        def withSession = server.last()

        then:
        [plain, withSession].every { !it.containsKey('traceparent') && !it.containsKey('tracestate') && !it.containsKey('baggage') }

        where:
        transport << ['netty', 'jdk']
    }

    void "propagateTraceContext sends no baggage, and propagateBaggage alone sends baggage and no trace context: #description"() {
        given:
        def client = managed(builder('netty').propagateTraceContext(trace).propagateBaggage(baggage))

        when:
        inSpan(['tenant': 'acme', 'plan': 'pro'], 'on') {
            client.executeBlocking(query())
        }

        then:
        (seen('traceparent') == [TRACEPARENT]) == trace
        (seen('tracestate') == ['vendor=on']) == trace
        seen('baggage').size() == (baggage ? 1 : 0)
        !baggage || (seen('baggage')[0].split(',') as List).toSet() == ['tenant=acme', 'plan=pro'] as Set

        where:
        description                | trace | baggage
        'trace context only'       | true  | false
        'baggage only'             | false | true
        'trace context and baggage' | true  | true
    }

    void "propagateBaggage percent-encodes a comma, a space and a non-ASCII character of a value as the W3C baggage format says"() {
        given:
        def client = managed(builder('netty').propagateBaggage(true))

        when:
        inSpan(['note': 'a b,c \u00e9']) {
            client.executeBlocking(query())
        }

        then:
        seen('baggage') == ['note=a%20b%2Cc%20%C3%A9']
    }

    void "a client-wide traceparent header is replaced by the propagated value when propagateTraceContext is #state, and kept when it is off"() {
        given:
        def stale = '00-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa-bbbbbbbbbbbbbbbb-00'
        def client = managed(builder('netty').header('traceparent', stale).propagateTraceContext(on))

        when:
        inSpan {
            client.executeBlocking(query())
        }

        then:
        seen('traceparent') == [on ? TRACEPARENT : stale]

        where:
        on    | state
        true  | 'on'
        false | 'off'
    }

    void "propagateBaggage sends no header when the context holds no baggage"() {
        given:
        def client = managed(builder('netty').propagateBaggage(true))

        when:
        inSpan {
            client.executeBlocking(query())
        }

        then:
        seen('baggage') == []
        seen('traceparent') == []
    }

    void "the context is that of the thread that makes the call, whichever thread completes it"() {
        given:
        def client = managed(builder('netty').propagateTraceContext(true))

        when: 'the call is sent inside the span and completes after the span is gone'
        CompletableFuture future = inSpan {
            client.executeAsync(query())
        }
        future.get(5, TimeUnit.SECONDS)
        def sentInside = seen('traceparent')
        server.requests().clear()

        and: 'a call from another thread that has no span carries none, although the thread that started it has one'
        inSpan {
            CompletableFuture.supplyAsync { client.executeBlocking(query()) }.get(5, TimeUnit.SECONDS)
        }

        then:
        sentInside == [TRACEPARENT]
        seen('traceparent') == []
    }

    void "a reactive call takes the context of the thread that subscribes, not of the thread that assembled it"() {
        given:
        def client = managed(builder('netty').propagateTraceContext(true))
        def assembledInside = inSpan {
            Mono.from(client.execute(query()))
        }
        def assembledOutside = Mono.from(client.execute(query()))

        when:
        assembledInside.block()
        def subscribedOutside = server.last()
        server.requests().clear()
        inSpan {
            assembledOutside.block()
        }

        then:
        !subscribedOutside.containsKey('traceparent')
        seen('traceparent') == [TRACEPARENT]
    }

    void "a customizer of the call can replace the trace headers, and a header that it sets is not added to"() {
        given:
        def client = managed(builder('netty').propagateTraceContext(true).propagateBaggage(true))

        when:
        inSpan(['tenant': 'acme']) {
            client.executeBlocking(query(), { MutableHttpRequest<?> http ->
                http.headers.set('traceparent', '00-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa-bbbbbbbbbbbbbbbb-00')
                http.headers.remove('baggage')
            } as Consumer<MutableHttpRequest<?>>)
        }

        then:
        seen('traceparent') == ['00-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa-bbbbbbbbbbbbbbbb-00']
        seen('baggage') == []
    }

    void "the trace headers are set before the client-wide customizers run, so that a customizer can read or replace them"() {
        given:
        def sawTraceparent = []
        def client = managed(builder('netty')
                .propagateTraceContext(true)
                .requestCustomizer({ MutableHttpRequest<?> http ->
                    sawTraceparent << http.headers.get('traceparent')
                } as Consumer<MutableHttpRequest<?>>))

        when:
        inSpan {
            client.executeBlocking(query())
        }

        then:
        sawTraceparent == [TRACEPARENT]
    }

    void "an injected client adds no trace header of its own: the builder settings do not reach it"() {
        given:
        def injected = context.getBean(ObservedClients).injected

        when:
        inSpan(['tenant': 'acme'], 'on') {
            injected.executeBlocking(query())
        }

        then:
        server.requests().size() == 1
        seen('traceparent') == []
        seen('tracestate') == []
        seen('baggage') == []
    }

    void "a builder that predates the settings refuses them instead of ignoring them"() {
        given:
        def legacy = new LegacyBuilder()

        when:
        legacy."$setting"(true)

        then:
        def refusal = thrown(UnsupportedOperationException)
        refusal.message == "${LegacyBuilder.name} does not support ${setting}".toString()

        where:
        setting << ['propagateTraceContext', 'propagateBaggage']
    }

    void "enabling a propagation without OpenTelemetry on the class path fails the build with a message that names the library: #setting"() {
        given:
        def hiding = new HidingClassLoader('io.opentelemetry.')
        def previous = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = hiding

        when:
        def failure = null
        try {
            def isolatedMapper = hiding.loadClass('io.micronaut.serde.ObjectMapper')
                    .getMethod('create', Map, String[]).invoke(null, [:], ['io.micronaut.graphql.tools.client'] as String[])
            def isolated = hiding.loadClass('io.micronaut.graphql.tools.client.GraphQLHttpClient').getMethod('builder').invoke(null)
            isolated.endpoint(URI.create("${server.base()}/graphql")).objectMapper(isolatedMapper)
            isolated."$setting"(true)
            isolated.build()
        } catch (Throwable e) {
            failure = e instanceof java.lang.reflect.InvocationTargetException ? e.cause : e
        } finally {
            Thread.currentThread().contextClassLoader = previous
        }

        then:
        failure instanceof IllegalStateException
        failure.message.contains(setting)
        failure.message.contains('io.opentelemetry:opentelemetry-api')
        failure.cause instanceof LinkageError

        where:
        setting << ['propagateTraceContext', 'propagateBaggage']
    }

    void "a build refused for a propagation setting without OpenTelemetry fails before the builder creates a transport: #setting"() {
        given:
        def hiding = new HidingClassLoader('io.opentelemetry.')
        def previous = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = hiding
        def created = new AtomicInteger()
        Class transportType = hiding.loadClass('io.micronaut.http.client.HttpClient')
        BiFunction stubFactory = { url, configuration ->
            created.incrementAndGet()
            Proxy.newProxyInstance(hiding, [transportType] as Class[]) { proxy, method, args -> null }
        } as BiFunction

        when:
        def failure = null
        try {
            def isolatedMapper = hiding.loadClass('io.micronaut.serde.ObjectMapper')
                    .getMethod('create', Map, String[]).invoke(null, [:], ['io.micronaut.graphql.tools.client'] as String[])
            def constructor = hiding.loadClass('io.micronaut.graphql.tools.client.internal.DefaultGraphQLHttpClientBuilder')
                    .getDeclaredConstructor(BiFunction)
            constructor.accessible = true
            def isolated = constructor.newInstance(stubFactory)
            isolated.endpoint(URI.create("${server.base()}/graphql")).objectMapper(isolatedMapper)
            isolated."$setting"(true)
            isolated.build()
        } catch (Throwable e) {
            failure = e instanceof InvocationTargetException ? e.cause : e
        } finally {
            Thread.currentThread().contextClassLoader = previous
        }

        then: 'the refusal reaches the caller as it is'
        failure instanceof IllegalStateException
        failure.message.contains(setting)
        failure.cause instanceof LinkageError

        and: 'no transport was created, so there is nothing to close'
        created.get() == 0

        where:
        setting << ['propagateTraceContext', 'propagateBaggage']
    }

    void "a builder that leaves the propagation off builds without OpenTelemetry on the class path, and calls"() {
        given:
        def hiding = new HidingClassLoader('io.opentelemetry.')
        def previous = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = hiding

        when:
        def response
        try {
            def isolatedMapper = hiding.loadClass('io.micronaut.serde.ObjectMapper')
                    .getMethod('create', Map, String[]).invoke(null, [:], ['io.micronaut.graphql.tools.client'] as String[])
            def isolated = hiding.loadClass('io.micronaut.graphql.tools.client.GraphQLHttpClient').getMethod('builder').invoke(null)
            def built = isolated.endpoint(URI.create("${server.base()}/graphql")).objectMapper(isolatedMapper)
                    .propagateTraceContext(false).propagateBaggage(false).build()
            try {
                def request = hiding.loadClass('io.micronaut.graphql.tools.client.GraphQLRequest').getMethod('builder').invoke(null)
                        .document('query Lookup { a }').build()
                response = built.executeBlocking(request).httpResponse().code()
            } finally {
                built.close()
            }
        } finally {
            Thread.currentThread().contextClassLoader = previous
        }

        then:
        response == 200
    }

    /** A builder as an older release of the library had it: only the abstract methods, so every later setting is the default one. */
    static class LegacyBuilder implements GraphQLHttpClient.Builder {
        GraphQLHttpClient.Builder endpoint(URI endpoint) { this }
        GraphQLHttpClient.Builder objectMapper(ObjectMapper objectMapper) { this }
        GraphQLHttpClient.Builder httpClient(io.micronaut.http.client.HttpClient httpClient) { this }
        GraphQLHttpClient.Builder sessionHeaders(Map<String, String> headers) { this }
        GraphQLHttpClient.Builder sessionClock(java.time.Clock clock) { this }
        GraphQLHttpClient.Managed build() { null }
    }
}
