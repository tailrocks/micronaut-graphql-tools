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
import example.explicit.ExplicitBook
import example.stamped.StampedBook
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.HttpClientConfiguration
import io.micronaut.serde.ObjectMapper
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.function.BiFunction
import java.util.function.Function

/**
 * A client from {@code GraphQLHttpClient.builder()} needs no mapper: it reads the packages of the generated code from the stamps on the
 * class path (or takes {@code modelPackages(...)}), builds a mapper of its own limited to those packages and the client package, and closes
 * that mapper with the client. A mapper that the caller gives is the caller's.
 */
class OwnedMapperSpec extends Specification {

    private static final String CLIENT_PACKAGE = 'io.micronaut.graphql.tools.client'

    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared URI endpoint
    @TempDir Path dir
    List<GraphQLHttpClient.Managed> clients = []
    List<URLClassLoader> loaders = []

    def setupSpec() {
        server.createContext('/graphql') { exchange ->
            byte[] answer = '{"data":{"title":"Dune","pages":412}}'.getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.sendResponseHeaders(200, answer.length)
            exchange.responseBody.write(answer)
            exchange.close()
        }
        server.start()
        endpoint = URI.create("http://127.0.0.1:${server.address.port}/graphql")
    }

    def cleanupSpec() {
        server.stop(0)
    }

    def cleanup() {
        clients*.close()
        loaders*.close()
    }

    def "a client with no mapper decodes the model of a package that a stamp names"() {
        given:
        def client = track(new DefaultGraphQLHttpClientBuilder(loader(['version=2.0.0\npackages=example.stamped\n'])).endpoint(endpoint).build())

        expect:
        client.executeBlocking(GraphQLRequest.builder(StampedBook).document('{ book }').build()).dataOrThrow() == new StampedBook('Dune', 412)
    }

    def "the default builder reads the stamps through the context class loader"() {
        given:
        def previous = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = loader(['version=2.0.0\npackages=example.stamped\n'])

        when:
        def client = track(GraphQLHttpClient.builder().endpoint(endpoint).build())

        then:
        client.executeBlocking(GraphQLRequest.builder(StampedBook).document('{ book }').build()).dataOrThrow() == new StampedBook('Dune', 412)

        cleanup:
        Thread.currentThread().contextClassLoader = previous
    }

    def "the mapper is limited to the client package and the stamped packages, sorted, whatever the number of stamps"() {
        given:
        List<String> asked = null

        when:
        track(builder(loader(stamps), { packages -> asked = packages; closeable() }).endpoint(endpoint).build())

        then:
        asked == [CLIENT_PACKAGE] + expected

        where:
        stamps                                                        || expected
        ['version=2.0.0\npackages=b.model,a.model\n']                 || ['a.model', 'b.model']
        ['packages=b.model\n', 'packages=a.model,b.model\n']          || ['a.model', 'b.model']
        ['version=1.0.0\n', 'version=2.0.0\npackages=a.model\n']      || ['a.model']
    }

    def "modelPackages replaces the scan, and a client with it needs no stamp"() {
        given:
        def client = track(new DefaultGraphQLHttpClientBuilder(loader([])).endpoint(endpoint).modelPackages('example.explicit').build())

        expect:
        client.executeBlocking(GraphQLRequest.builder(ExplicitBook).document('{ book }').build()).dataOrThrow() == new ExplicitBook('Dune', 412)
    }

    def "modelPackages wins over the stamps: the packages of a stamp are not in the mapper"() {
        given:
        List<String> asked = null
        def stamps = loader(['version=2.0.0\npackages=example.stamped\n'])

        when:
        track(builder(stamps, { packages -> asked = packages; closeable() }).endpoint(endpoint).modelPackages('example.explicit', 'example.other').build())

        then:
        asked == [CLIENT_PACKAGE, 'example.explicit', 'example.other']
    }

    def "a client with no stamp that names a package fails in build() and names both ways out"() {
        given:
        def created = false

        when:
        builder(loader(stamps), { packages -> created = true; closeable() }).endpoint(endpoint).build()

        then:
        def failure = thrown(IllegalStateException)
        failure.message.contains('objectMapper(...)')
        failure.message.contains('modelPackages(...)')
        !created

        where:
        stamps << [[], ['version=1.0.0\n'], ['version=2.0.0\npackages=\n']]
    }

    def "the mapper of the client is closed by close(), once, however often close() is called"() {
        given:
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def client = builder(loader(['packages=example.stamped\n']), { packages -> mapper }).endpoint(endpoint).build()

        when:
        client.close()
        client.close()

        then:
        1 * mapper.close()
    }

    def "close() closes the transport first and the mapper after it"() {
        given:
        def transport = Mock(HttpClient)
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def client = managed(transport, mapper)

        when:
        client.close()

        then:
        1 * transport.close()

        then:
        1 * mapper.close()
    }

    def "the mapper is closed although the transport fails to close, and the failure of the transport is thrown"() {
        given:
        def transport = Mock(HttpClient)
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def client = managed(transport, mapper)
        def failure = new IllegalStateException('the transport')

        when:
        client.close()

        then:
        1 * transport.close() >> { throw failure }
        1 * mapper.close()
        def caught = thrown(IllegalStateException)
        caught.is(failure)
        caught.suppressed.length == 0
    }

    def "when the transport and the mapper both fail to close, the failure of the transport is thrown with the one of the mapper suppressed"() {
        given:
        def transport = Mock(HttpClient)
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def client = managed(transport, mapper)
        def transportFailure = new IllegalStateException('the transport')
        def mapperFailure = new IllegalArgumentException('the mapper')

        when:
        client.close()

        then:
        1 * transport.close() >> { throw transportFailure }
        1 * mapper.close() >> { throw mapperFailure }
        def caught = thrown(IllegalStateException)
        caught.is(transportFailure)
        caught.suppressed.toList() == [mapperFailure]
    }

    def "the failure of the mapper is thrown when the transport closes"() {
        given:
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def client = managed(Mock(HttpClient), mapper)
        def failure = new IllegalStateException('the mapper')

        when:
        client.close()

        then:
        1 * mapper.close() >> { throw failure }
        def caught = thrown(IllegalStateException)
        caught.is(failure)
    }

    def "a transport that cannot be created in build() leaves the mapper closed and the failure unchanged"() {
        given:
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def failure = new IllegalStateException('no transport')
        def builder = new DefaultGraphQLHttpClientBuilder(loader(['packages=example.stamped\n']), { packages -> mapper },
                { URL url, HttpClientConfiguration configuration -> throw failure } as BiFunction<URL, HttpClientConfiguration, HttpClient>)

        when:
        builder.endpoint(endpoint).build()

        then:
        1 * mapper.close()
        def caught = thrown(IllegalStateException)
        caught.is(failure)
    }

    def "an owned mapper and a transport made from the configuration are both created, with the configuration as given, and closed in order"() {
        given:
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def transport = Mock(HttpClient)
        def configuration = new DefaultHttpClientConfiguration()
        configuration.setFollowRedirects(true)
        List<HttpClientConfiguration> seen = []
        def builder = new DefaultGraphQLHttpClientBuilder(loader(['packages=example.stamped\n']), { packages -> mapper },
                { URL url, HttpClientConfiguration given ->
                    seen << given
                    transport
                } as BiFunction<URL, HttpClientConfiguration, HttpClient>)

        when:
        def client = builder.endpoint(endpoint).httpClientConfiguration(configuration).build()
        client.close()

        then:
        seen.size() == 1
        seen[0].is(configuration)
        1 * transport.close()
        1 * mapper.close()
    }

    def "an owned mapper with a transport made by default gets a configuration that does not follow redirects"() {
        given:
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def transport = Mock(HttpClient)
        List<HttpClientConfiguration> seen = []
        def builder = new DefaultGraphQLHttpClientBuilder(loader(['packages=example.stamped\n']), { packages -> mapper },
                { URL url, HttpClientConfiguration given ->
                    seen << given
                    transport
                } as BiFunction<URL, HttpClientConfiguration, HttpClient>)

        when:
        builder.endpoint(endpoint).build().close()

        then:
        seen*.followRedirects == [false]
        1 * transport.close()
        1 * mapper.close()
    }

    def "both a borrowed transport and a transport configuration fail before the mapper or the transport is created"() {
        given:
        def created = []
        def builder = new DefaultGraphQLHttpClientBuilder(loader(['packages=example.stamped\n']), { packages ->
            created << 'mapper'
            Mock(ObjectMapper.CloseableObjectMapper)
        }, { URL url, HttpClientConfiguration given ->
            created << 'transport'
            Mock(HttpClient)
        } as BiFunction<URL, HttpClientConfiguration, HttpClient>)

        when:
        builder.endpoint(endpoint).httpClient(Mock(HttpClient)).httpClientConfiguration(new DefaultHttpClientConfiguration()).build()

        then:
        def failure = thrown(IllegalStateException)
        failure.message.contains('httpClientConfiguration')
        created.isEmpty()
    }

    def "a transport made from the configuration that fails to close keeps its exception and the mapper's is suppressed"() {
        given:
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def transport = Mock(HttpClient)
        def builder = new DefaultGraphQLHttpClientBuilder(loader(['packages=example.stamped\n']), { packages -> mapper },
                { URL url, HttpClientConfiguration given -> transport } as BiFunction<URL, HttpClientConfiguration, HttpClient>)
        def client = builder.endpoint(endpoint).httpClientConfiguration(new DefaultHttpClientConfiguration()).build()
        def transportFailure = new IllegalStateException('the transport')
        def mapperFailure = new IllegalStateException('the mapper')

        when:
        client.close()

        then:
        1 * transport.close() >> { throw transportFailure }
        1 * mapper.close() >> { throw mapperFailure }
        def failure = thrown(IllegalStateException)
        failure.is(transportFailure)
        failure.suppressed.toList() == [mapperFailure]
    }

    def "a build() that fails after the mapper and the transport exist closes both and keeps the failure"() {
        given:
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def transport = Mock(HttpClient)
        def builder = new DefaultGraphQLHttpClientBuilder(loader(['packages=example.stamped\n']), { packages -> mapper },
                { URL url, HttpClientConfiguration configuration -> transport } as BiFunction<URL, HttpClientConfiguration, HttpClient>)
        builder.endpoint(endpoint)
        builder.@sessionClock = null

        when:
        builder.build()

        then:
        def failure = thrown(NullPointerException)
        failure.message == 'sessionClock'
        1 * transport.close()
        1 * mapper.close()
    }

    def "a failure to close during the cleanup of build() is suppressed and the failure of build() is thrown"() {
        given:
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def transport = Mock(HttpClient)
        def builder = new DefaultGraphQLHttpClientBuilder(loader(['packages=example.stamped\n']), { packages -> mapper },
                { URL url, HttpClientConfiguration configuration -> transport } as BiFunction<URL, HttpClientConfiguration, HttpClient>)
        builder.endpoint(endpoint)
        builder.@sessionClock = null
        def transportFailure = new IllegalStateException('the transport')

        when:
        builder.build()

        then:
        1 * transport.close() >> { throw transportFailure }
        1 * mapper.close()
        def failure = thrown(NullPointerException)
        failure.suppressed.toList() == [transportFailure]
    }

    def "a borrowed transport is not closed when build() fails, but the mapper is"() {
        given:
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)
        def borrowed = Mock(HttpClient)
        def builder = builder(loader(['packages=example.stamped\n']), { packages -> mapper }).endpoint(endpoint).httpClient(borrowed)
        builder.@sessionClock = null

        when:
        builder.build()

        then:
        thrown(NullPointerException)
        0 * borrowed.close()
        1 * mapper.close()
    }

    def "the mapper of a client stays open while the client is open"() {
        given:
        def mapper = Mock(ObjectMapper.CloseableObjectMapper)

        when:
        def client = builder(loader(['packages=example.stamped\n']), { packages -> mapper }).endpoint(endpoint).build()

        then:
        0 * mapper.close()

        cleanup:
        client.close()
    }

    def "a mapper that the caller gives is used as it is, never read from a stamp and never closed"() {
        given:
        def given = Mock(ObjectMapper.CloseableObjectMapper)
        def stamps = new ClassLoader(null) {
            @Override
            Enumeration<URL> getResources(String name) {
                throw new AssertionError("a client with an objectMapper must not read $name")
            }
        }
        def created = false
        def client = builder(stamps, { packages -> created = true; closeable() }).endpoint(endpoint).objectMapper(given).build()

        when:
        client.close()

        then:
        0 * given.close()
        !created
    }

    def "modelPackages with objectMapper is rejected by build() and creates no mapper"() {
        given:
        def created = false
        def builder = builder(loader([]), { packages -> created = true; closeable() })
                .endpoint(endpoint).objectMapper(Mock(ObjectMapper)).modelPackages('example.stamped')

        when:
        builder.build()

        then:
        def failure = thrown(IllegalStateException)
        failure.message.contains('modelPackages(...)')
        failure.message.contains('objectMapper(...)')
        !created
    }

    def "an invalid endpoint fails before any mapper is created"() {
        given:
        def created = false
        def builder = builder(loader(['packages=example.stamped\n']), { packages -> created = true; closeable() })

        when:
        builder.endpoint(URI.create('/graphql')).build()

        then:
        thrown(IllegalArgumentException)
        !created
    }

    def "a missing endpoint is reported before a missing package"() {
        when:
        builder(loader([]), { packages -> closeable() }).build()

        then:
        def failure = thrown(IllegalStateException)
        failure.message == 'The endpoint setting is required to build a GraphQLHttpClient'
    }

    def "modelPackages checks its names when they are set"() {
        when:
        new DefaultGraphQLHttpClientBuilder().modelPackages(names as String[])

        then:
        thrown(exception)

        where:
        names                       | exception
        []                          | IllegalArgumentException
        ['']                        | IllegalArgumentException
        ['a.model', ' ']            | IllegalArgumentException
        ['a..model']                | IllegalArgumentException
        ['a.model;']                | IllegalArgumentException
        ['1a']                      | IllegalArgumentException
        [null]                      | NullPointerException
    }

    def "a builder that predates modelPackages refuses it, as it does the other later settings"() {
        given:
        def old = new GraphQLHttpClient.Builder() {
            GraphQLHttpClient.Builder endpoint(URI endpoint) { this }
            GraphQLHttpClient.Builder objectMapper(ObjectMapper objectMapper) { this }
            GraphQLHttpClient.Builder httpClient(io.micronaut.http.client.HttpClient httpClient) { this }
            GraphQLHttpClient.Builder sessionHeaders(Map<String, String> headers) { this }
            GraphQLHttpClient.Builder sessionClock(java.time.Clock clock) { this }
            GraphQLHttpClient.Managed build() { null }
        }

        when:
        old.modelPackages('a.model')

        then:
        thrown(UnsupportedOperationException)
    }

    private static DefaultGraphQLHttpClientBuilder builder(ClassLoader stamps, Closure<ObjectMapper.CloseableObjectMapper> factory) {
        new DefaultGraphQLHttpClientBuilder(stamps, { List<String> packages -> factory.call(packages) } as Function<List<String>, ObjectMapper.CloseableObjectMapper>)
    }

    /** What the builder hands out for a client that owns the transport and the mapper that the test chooses. */
    private GraphQLHttpClient.Managed managed(HttpClient transport, ObjectMapper.CloseableObjectMapper mapper) {
        GraphQLHttpClientFactory.createManaged(transport, GraphQLCodec.create(mapper), endpoint.toString(), '/graphql',
                CookieJar.Limits.DEFAULT, DefaultGraphQLHttpClient.EMPTY_OBSERVERS, null, [:], java.time.Clock.systemUTC(), false, transport, mapper)
    }

    private ObjectMapper.CloseableObjectMapper closeable() {
        Mock(ObjectMapper.CloseableObjectMapper)
    }

    private GraphQLHttpClient.Managed track(GraphQLHttpClient.Managed client) {
        clients << client
        client
    }

    /** A class loader that sees one stamp for each of the contents, as the jars of several modules would show them. */
    private ClassLoader loader(List<String> stamps) {
        List<URL> roots = stamps.collect { content ->
            Path root = dir.resolve(UUID.randomUUID().toString())
            Path file = root.resolve(GeneratorVersionGuard.STAMP)
            Files.createDirectories(file.parent)
            Files.writeString(file, content, StandardCharsets.UTF_8)
            root.toUri().toURL()
        }
        def created = new URLClassLoader(roots as URL[], OwnedMapperSpec.classLoader)
        loaders << created
        created
    }
}
