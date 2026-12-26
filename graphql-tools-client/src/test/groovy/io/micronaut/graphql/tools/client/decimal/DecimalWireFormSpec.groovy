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
package io.micronaut.graphql.tools.client.decimal

import com.sun.net.httpserver.HttpServer
import io.micronaut.context.ApplicationContext
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.OperationDescriptor
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.Upload
import io.micronaut.graphql.tools.client.internal.GraphQLClientConfiguration
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.graphql.tools.client.internal.ws.DefaultGraphQLWebSocketClient
import io.micronaut.http.client.LoadBalancer
import io.micronaut.inject.qualifiers.Qualifiers
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.serde.ObjectMapper
import io.micronaut.websocket.WebSocketClientRegistry
import reactor.core.publisher.Flux
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * Where a decimal passes through a double on the client, a number loses its scale and, with many digits, its value. A string keeps
 * both, on every one of these paths: this is what the guide tells an application to use. The cases with a number pin what the guide
 * says about it, so that a change of Micronaut Serialization shows here.
 */
class DecimalWireFormSpec extends Specification {

    private static final List CASES = [
            // the value in the JSON, the value that is read
            ['"10.00"', '10.00'],
            ['"12345678901234567.89"', '12345678901234567.89'],
            ['10.00', '10.0'],
            ['12345678901234567.89', '12345678901234568'],
    ]

    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client', 'io.micronaut.graphql.tools.client.decimal')
    @Shared @AutoCleanup EmbeddedServer sockets = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1])
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared GraphQLHttpClient.Managed client
    @Shared volatile String answer = '{"data":{}}'
    @Shared volatile String sent

    def setupSpec() {
        server.createContext('/graphql') { exchange ->
            sent = new String(exchange.requestBody.readAllBytes(), StandardCharsets.UTF_8)
            byte[] body = answer.getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.sendResponseHeaders(200, body.length)
            exchange.responseBody.write(body)
            exchange.close()
        }
        server.start()
        client = GraphQLHttpClient.builder().endpoint(URI.create("http://127.0.0.1:${server.address.port}/graphql")).objectMapper(mapper).build()
    }

    def cleanupSpec() {
        client?.close()
        server.stop(0)
    }

    def "a result with a fragment reads #json as #expected"() {
        given:
        answer = '{"data":{"amount":' + json + '}}'

        when:
        def result = client.executeBlocking(GraphQLRequest.builder(SpreadPrice).document('{ amount }').build()).data()

        then:
        result.price().amount().toPlainString() == expected

        where:
        [json, expected] << CASES
    }

    def "the decoders of a descriptor read #json as #expected"() {
        given:
        def generated = descriptor(Price)
        def written = descriptor(PlainPrice)
        def data = '{"price":{"amount":' + json + '}}'
        def body = '{"data":' + data + '}'

        expect:
        [generated, written].every {
            it.decodeData(mapper, data).amount().toPlainString() == expected &&
                    it.decodeResponse(mapper, body).data().amount().toPlainString() == expected &&
                    it.decodePayload(mapper, body.getBytes(StandardCharsets.UTF_8)).data().amount().toPlainString() == expected
        }

        where:
        [json, expected] << CASES
    }

    def "a number keeps its digits in a union only when __typename is the first field: #json"() {
        expect:
        mapper.readValue(json, Offer).amount().toPlainString() == expected

        where:
        json                                      || expected
        '{"__typename":"Sale","amount":10.00}'    || '10.00'
        '{"amount":10.00,"__typename":"Sale"}'    || '10.0'
    }

    def "a model with no codec reads a whole number of a tree with a fraction"() {
        expect:
        descriptor(PlainPrice).decodeData(mapper, '{"price":{"amount":1}}').amount().toPlainString() == '1.0'
    }

    def "a subscription reads #type.simpleName of #kind as #expected"() {
        given:
        def subscriptions = new DefaultGraphQLWebSocketClient(
                context.getBean(WebSocketClientRegistry).resolveWebSocketClient(null,
                        LoadBalancer.fixed(URI.create("ws://localhost:${sockets.port}")), null, context),
                context.getBean(GraphQLCodec), context.getBean(TaskScheduler, Qualifiers.byName(TaskExecutors.SCHEDULED)),
                Duration.ofSeconds(30), null, context.getBean(GraphQLClientConfiguration.Subscriptions).maxPendingResults, '/subscriptions')
        def request = GraphQLRequest.builder(type).document('subscription($count: Int, $end: String) { amount }')
                .variables([count: 0, end: kind]).build()

        when:
        def results = Flux.from(subscriptions.subscribe(request)).collectList().block(Duration.ofSeconds(20))

        then:
        results*.data()*.amount()*.toPlainString() == [expected]

        where:
        type       | kind            || expected
        Price      | 'amount-string' || '10.00'
        PlainPrice | 'amount-string' || '10.00'
        Price      | 'amount-number' || '10.0'
        PlainPrice | 'amount-number' || '10.0'
    }

    def "a request with an upload of a generated client sends a decimal as a string"() {
        given:
        answer = '{"data":{"price":{"amount":"1"}}}'
        def variables = new PriceVariables(12345678901234567.89G, Upload.ofBytes('a', null, [1] as byte[]))

        when:
        client.executeBlocking(upload(variables))

        then:
        sent.contains('"price":"12345678901234567.89",')
    }

    def "a request with an upload sends the variable #price as #expected"() {
        given:
        answer = '{"data":{}}'

        when:
        client.executeBlocking(GraphQLRequest.builder().document('mutation($price: BigDecimal, $file: Upload!) { a }')
                .variable('price', price).variable('file', Upload.ofBytes('a', null, [1] as byte[])).build())

        then:
        (sent =~ /"price":([^,}]+)/)[0][1] == expected

        where:
        price                  || expected
        '12345678901234567.89' || '"12345678901234567.89"'
        12345678901234567.89G  || '1.2345678901234568E16'
        '10.00'                || '"10.00"'
        10.00G                 || '10.0'
    }

    private static OperationDescriptor<PriceVariables, Price> upload(PriceVariables variables) {
        new OperationDescriptor<PriceVariables, Price>() {
            String getName() { 'Upload' }
            OperationType getKind() { OperationType.MUTATION }
            String getDocument() { 'mutation Upload($price: BigDecimal, $file: Upload!) { price(price: $price, file: $file) { amount } }' }
            String getHash() { '0' * 64 }
            PriceVariables getVariables() { variables }
            Argument<Price> getResultType() { Argument.of(Price) }
            String getRootField() { 'price' }
        }
    }

    private static <T> OperationDescriptor<Object, T> descriptor(Class<T> type) {
        new OperationDescriptor<Object, T>() {
            String getName() { 'Price' }
            OperationType getKind() { OperationType.QUERY }
            String getDocument() { 'query Price { price { amount } }' }
            String getHash() { '0' * 64 }
            Object getVariables() { new Object() }
            Argument<T> getResultType() { Argument.of(type) }
            String getRootField() { 'price' }
        }
    }
}
