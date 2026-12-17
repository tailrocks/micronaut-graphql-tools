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
package io.micronaut.graphql.tools.client.internal

import com.sun.net.httpserver.HttpServer
import io.micronaut.context.ApplicationContext
import io.micronaut.core.convert.ConversionService
import io.micronaut.core.io.ResourceResolver
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.http.HttpMethod
import io.micronaut.http.MutableHttpRequest
import io.micronaut.http.bind.DefaultRequestBinderRegistry
import io.micronaut.http.body.MessageBodyHandlerRegistry
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.LoadBalancer
import io.micronaut.http.client.netty.DefaultHttpClient
import io.micronaut.http.client.jdk.DefaultJdkHttpClient
import io.micronaut.http.client.jdk.JdkClientSslBuilder
import io.micronaut.http.client.jdk.cookie.DefaultCookieDecoder
import io.micronaut.http.codec.MediaTypeCodecRegistry
import io.micronaut.http.cookie.Cookie
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Consumer

/**
 * The request that each transport gets. The test classpath carries the Netty client next to the JDK client, and the static
 * {@code HttpRequest} factories hand out the Netty request there. The Netty transport keeps that request; the JDK transport, whose
 * stock {@code DefaultCookieDecoder} reads the cookies through {@code HttpRequest.getCookies()}, which a Netty request does not
 * implement, gets a request that it can read.
 */
class TransportRequestSpec extends Specification {

    @Shared List<Map<String, Object>> seen = new CopyOnWriteArrayList<>()
    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @Shared @AutoCleanup DefaultJdkHttpClient jdkTransport
    @Shared @AutoCleanup GraphQLHttpClient.Managed jdk
    @Shared @AutoCleanup GraphQLHttpClient.Managed netty

    def setupSpec() {
        server.createContext('/graphql') { exchange ->
            seen << [method: exchange.requestMethod, cookies: exchange.requestHeaders.get('Cookie') ?: [], query: exchange.requestURI.rawQuery]
            byte[] answer = '{"data":{"a":1}}'.getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.sendResponseHeaders(200, answer.length)
            exchange.responseBody.write(answer)
            exchange.close()
        }
        server.start()
        String base = "http://127.0.0.1:${server.address.port}"
        ConversionService conversion = context.getBean(ConversionService)
        jdkTransport = new DefaultJdkHttpClient(LoadBalancer.fixed(URI.create(base)), null, new DefaultHttpClientConfiguration(), null, null,
                null, context.getBean(MediaTypeCodecRegistry), context.getBean(MessageBodyHandlerRegistry),
                new DefaultRequestBinderRegistry(conversion), null, conversion, new JdkClientSslBuilder(new ResourceResolver()),
                new DefaultCookieDecoder())
        jdk = GraphQLHttpClient.builder().endpoint(URI.create("$base/graphql")).httpClient(jdkTransport).objectMapper(mapper).build()
        netty = GraphQLHttpClient.builder().endpoint(URI.create("$base/graphql")).objectMapper(mapper).build()
    }

    def cleanupSpec() {
        server.stop(0)
    }

    def setup() {
        seen.clear()
    }

    private static GraphQLRequest<Map<String, Object>> query(HttpMethod method = HttpMethod.POST) {
        GraphQLRequest.builder().document('{ a }').httpMethod(method).build()
    }

    private static Consumer<MutableHttpRequest<?>> customizer(Closure<?> change) {
        change as Consumer<MutableHttpRequest<?>>
    }

    void "a #method request runs on the JDK transport"() {
        when:
        def response = jdk.executeBlocking(query(method))

        then:
        response.data == [a: 1]
        seen*.method == [method.name()]

        where:
        method << [HttpMethod.POST, HttpMethod.GET]
    }

    void "a session sends its cookies on the JDK transport"() {
        given:
        GraphQLSession session = jdk.newSession([GraphQLSession.Cookie.of('sid', 'a')])

        when:
        session.executeBlocking(query())

        then:
        seen*.cookies == [['sid=a']]
    }

    void "the cookies that a customizer adds go out in one Cookie header on the #transport transport"() {
        when:
        client.executeBlocking(query(), customizer { it.cookie(Cookie.of('a', '1')).cookie(Cookie.of('b', '2')) })

        then:
        seen.size() == 1
        seen[0].cookies.size() == 1
        seen[0].cookies[0].split('; ') as Set == ['a=1', 'b=2'] as Set

        where:
        transport | client
        'JDK'     | jdk
        'Netty'   | netty
    }

    void "a query parameter that a customizer adds reaches the server on the Netty transport"() {
        when:
        netty.executeBlocking(query(HttpMethod.GET), customizer { it.parameters.add('key', 'v') })

        then:
        seen.size() == 1
        seen[0].query.endsWith('&key=v')
    }

    void "the Netty client and its subclasses keep the Netty request, and the JDK client does not"() {
        given:
        def subclass = new DefaultHttpClient(URI.create('http://127.0.0.1')) {}

        expect:
        DefaultGraphQLHttpClient.isNettyClient(subclass)
        !DefaultGraphQLHttpClient.isNettyClient(jdkTransport)

        cleanup:
        subclass.close()
    }
}
