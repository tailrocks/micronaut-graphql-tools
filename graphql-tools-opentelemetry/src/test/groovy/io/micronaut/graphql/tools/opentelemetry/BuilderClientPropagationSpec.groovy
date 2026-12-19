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
package io.micronaut.graphql.tools.opentelemetry

import io.micronaut.context.annotation.Requires
import io.micronaut.context.env.PropertySource
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.http.HttpRequest
import io.micronaut.http.annotation.RequestFilter
import io.micronaut.http.annotation.ServerFilter
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.serde.ObjectMapper
import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.api.baggage.Baggage
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.context.Scope
import io.opentelemetry.sdk.trace.data.SpanData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import spock.util.concurrent.PollingConditions

/**
 * A client from the builder joins the trace of its caller when it is asked to: with `propagateTraceContext` the server span of the
 * call is a child of the span that was current, without it the server starts a trace of its own. An injected client keeps the
 * propagation of Micronaut Tracing and is not affected by the builder settings.
 */
class BuilderClientPropagationSpec extends AbstractOpenTelemetrySpec {

    void "with propagateTraceContext the server span of a call is a child of the span that was current, and without it a new trace"() {
        given:
        startLoopback('OpenTelemetryBuilderPropagation')
        def client = builderClient { it.propagateTraceContext(propagate) }

        when:
        Span caller = tracer().spanBuilder('caller').startSpan()
        Scope scope = caller.makeCurrent()
        try {
            client.executeBlocking(query())
        } finally {
            scope.close()
            caller.end()
        }
        SpanData server = serverSpans(1).first()

        then:
        (server.traceId == caller.spanContext.traceId) == propagate
        (server.parentSpanId == caller.spanContext.spanId) == propagate

        cleanup:
        client?.close()

        where:
        propagate << [true, false]
    }

    void "a call of a session from the builder joins the trace in the same way"() {
        given:
        startLoopback('OpenTelemetryBuilderPropagation')
        def client = builderClient { it.propagateTraceContext(true) }

        when:
        Span caller = tracer().spanBuilder('caller').startSpan()
        Scope scope = caller.makeCurrent()
        try {
            client.newSession().executeBlocking(query())
        } finally {
            scope.close()
            caller.end()
        }
        SpanData server = serverSpans(1).first()

        then:
        server.traceId == caller.spanContext.traceId
        server.parentSpanId == caller.spanContext.spanId

        cleanup:
        client?.close()
    }

    void "a call with no active span starts a trace of its own on the server, and the client makes no span"() {
        given:
        startLoopback('OpenTelemetryBuilderPropagation')
        def client = builderClient { it.propagateTraceContext(true).propagateBaggage(true) }

        when:
        client.executeBlocking(query())
        SpanData server = serverSpans(1).first()

        then:
        server.parentSpanId == '0000000000000000'
        finished().findAll { it.kind == SpanKind.CLIENT }.isEmpty()

        cleanup:
        client?.close()
    }

    void "baggage reaches the server only with propagateBaggage"() {
        given:
        startLoopback('OpenTelemetryBuilderPropagation')
        def client = builderClient { it.propagateTraceContext(true).propagateBaggage(baggage) }

        when:
        Span caller = tracer().spanBuilder('caller').startSpan()
        Scope spanScope = caller.makeCurrent()
        Scope baggageScope = Baggage.builder().put('tenant', 'acme').build().makeCurrent()
        try {
            client.executeBlocking(query())
        } finally {
            baggageScope.close()
            spanScope.close()
            caller.end()
        }
        serverSpans(1)

        then:
        (context.getBean(Echo).lastBaggage == 'tenant=acme') == baggage
        baggage || context.getBean(Echo).lastBaggage == null

        cleanup:
        client?.close()

        where:
        baggage << [true, false]
    }

    void "an injected client keeps the propagation of Micronaut Tracing, with its own client span between the caller and the server"() {
        given:
        startLoopback('OpenTelemetryBuilderPropagation')
        Span caller = tracer().spanBuilder('caller').startSpan()
        Scope scope = caller.makeCurrent()

        when:
        try {
            context.getBean(LoopbackClient).client.executeBlocking(query())
        } finally {
            scope.close()
            caller.end()
        }
        SpanData server = serverSpans(1).first()
        SpanData clientSpan = finished().find { it.kind == SpanKind.CLIENT }

        then:
        clientSpan != null
        clientSpan.parentSpanId == caller.spanContext.spanId
        server.traceId == caller.spanContext.traceId
        server.parentSpanId == clientSpan.spanId
    }

    private void startLoopback(String specName) {
        start(specName, ['micronaut.server.port': -1])
        EmbeddedServer server = context.getBean(EmbeddedServer).start()
        context.environment.addPropertySource(PropertySource.of('graphql-loopback-address',
                ['micronaut.http.services.graphql-loopback.urls': server.URL.toString()]))
    }

    private GraphQLHttpClient.Managed builderClient(Closure<?> settings) {
        EmbeddedServer server = context.getBean(EmbeddedServer)
        def builder = GraphQLHttpClient.builder()
                .endpoint(URI.create("${server.URL}/graphql"))
                .objectMapper(context.getBean(ObjectMapper))
        settings.call(builder)
        builder.build()
    }

    private io.opentelemetry.api.trace.Tracer tracer() {
        context.getBean(OpenTelemetry).getTracer('test')
    }

    private static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().document('{ hello }').build()
    }

    /** The finished server spans, once there are at least the given number of them. */
    private List<SpanData> serverSpans(int count) {
        new PollingConditions(timeout: 5).eventually {
            assert finished().findAll { it.kind == SpanKind.SERVER }.size() >= count
        }
        finished().findAll { it.kind == SpanKind.SERVER }
    }

    /** Remembers the baggage header of the last request that the loopback server received. */
    @Requires(property = 'spec.name', pattern = 'OpenTelemetryBuilderPropagation')
    @ServerFilter('/**')
    static class Echo {
        volatile String lastBaggage

        @RequestFilter
        void record(HttpRequest<?> request) {
            lastBaggage = request.headers.get('baggage')
        }
    }

    @Requires(property = 'spec.name', pattern = 'OpenTelemetryBuilderPropagation')
    @Singleton
    static class LoopbackClient {
        @Inject
        @GraphQLClient('graphql-loopback')
        GraphQLHttpClient client
    }
}
