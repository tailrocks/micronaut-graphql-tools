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
package io.micronaut.graphql.tools.upload

import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import graphql.GraphQL
import graphql.Scalars
import graphql.schema.GraphQLScalarType
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.internal.http.LibraryGraphQLController
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping
import io.micronaut.graphql.tools.upload.internal.GraphQLMultipartController
import io.micronaut.graphql.tools.upload.internal.UploadScalarFactory
import io.micronaut.http.annotation.RequestFilter
import io.micronaut.http.annotation.ServerFilter
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Post
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.multipart.MultipartBody
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.web.router.RouteAttributes
import io.micronaut.web.router.Router
import jakarta.inject.Singleton
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono
import spock.lang.Specification

import java.util.concurrent.CopyOnWriteArrayList

/**
 * {@code micronaut.graphql.tools.http.enabled=false} with the upload module on the classpath: the library registers neither
 * its route nor the multipart route at {@code graphql.path}, so a multipart POST reaches the application's controller.
 */
class HttpRouteSwitchSpec extends Specification {

    static final String SPEC_NAME = 'HttpRouteSwitchSpec'

    private ApplicationContext start(boolean libraryRoute) {
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry()
        registry.merge(new SchemaParser().parse('schema { query: Query }\ntype Query { ping: String }'))
        ApplicationContext.builder(
                ['spec.name'                             : SPEC_NAME,
                 'micronaut.server.host'                 : '127.0.0.1',
                 'micronaut.server.port'                 : -1,
                 'micronaut.graphql.tools.http.enabled'  : libraryRoute,
                 'graphql.graphql-ws.enabled'            : false,
                 'graphql.graphiql.enabled'              : false], 'test')
                .singletons(registry)
                .start()
    }

    private static List<String> controllersAt(ApplicationContext context, String path) {
        context.getBean(Router).uriRoutes()
                .filter { it.uriMatchTemplate.toPathString() == path }
                .map { it.declaringType.name }
                .distinct()
                .toList()
    }

    void "the library routes are not beans and a multipart POST reaches the application controller"() {
        given:
        def context = start(false)
        def server = context.getBean(EmbeddedServer).start()
        def client = context.createBean(HttpClient, server.URL)

        when:
        def body = MultipartBody.builder()
                .addPart('operations', '{"query":"{ ping }"}')
                .addPart('map', '{}')
                .build()
        def answer = client.toBlocking().retrieve(
                HttpRequest.POST('/graphql', body).contentType(MediaType.MULTIPART_FORM_DATA_TYPE), String)

        then:
        answer == 'application route: pong'
        !context.containsBean(GraphQLMultipartController)
        !context.containsBean(LibraryGraphQLController)
        controllersAt(context, '/graphql') == [ApplicationRoute.name]
        context.getBean(GraphQLInvocation).class.name.contains('LibraryGraphQLInvocation')

        cleanup:
        client?.close()
        context?.close()
    }

    void "by default the library serves the route and its multipart route"() {
        given:
        def context = start(true)

        expect:
        context.containsBean(GraphQLMultipartController)
        context.containsBean(LibraryGraphQLController)

        cleanup:
        context?.close()
    }

    void "a server filter tells the multipart route from the other routes by its annotation"() {
        given:
        def context = start(true)
        def server = context.getBean(EmbeddedServer).start()
        def client = context.createBean(HttpClient, server.URL)
        def marks = context.getBean(UploadMarks)

        when:
        def body = MultipartBody.builder().addPart('operations', '{"query":"{ ping }"}').addPart('map', '{}').build()
        client.toBlocking().retrieve(HttpRequest.POST('/graphql', body).contentType(MediaType.MULTIPART_FORM_DATA_TYPE), String)
        client.toBlocking().retrieve(HttpRequest.POST('/graphql', '{"query":"{ ping }"}'), String)

        then:
        marks.seen == [true, false]

        cleanup:
        client?.close()
        context?.close()
    }

    void "the scalar of the module can be switched off, so that a mapping of the application takes its place"() {
        given:
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry()
        registry.merge(new SchemaParser().parse('scalar Upload\ntype Query { ping: String }'))
        def context = ApplicationContext.builder(['spec.name': SPEC_NAME, 'micronaut.server.port': -1,
                'graphql.graphql-ws.enabled': false, 'graphql.graphiql.enabled': false,
                'micronaut.graphql.tools.upload.scalar.enabled': false,
                'micronaut.graphql.tools.allow.unreachable': ['Upload']], 'test')
                .singletons(registry, GraphQLScalarMapping.builder(
                        GraphQLScalarType.newScalar(Scalars.GraphQLString).name('Upload').build()).inputClasses(String).build())
                .start()

        when:
        context.getBean(GraphQL)

        then:
        !context.containsBean(UploadScalarFactory)

        cleanup:
        context?.close()
    }

    @ServerFilter('/graphql')
    @Requires(property = 'spec.name', value = SPEC_NAME)
    static class UploadMarks {

        final List<Boolean> seen = new CopyOnWriteArrayList<>()

        @RequestFilter
        void mark(HttpRequest<?> request) {
            seen << RouteAttributes.getRouteMatch(request)
                    .map { it.annotationMetadata.hasAnnotation(GraphQLUploadRoute) }
                    .orElse(false)
        }
    }

    @Controller('/graphql')
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'micronaut.graphql.tools.http.enabled', value = 'false')
    static class ApplicationRoute {

        private final GraphQLInvocation invocation

        ApplicationRoute(GraphQLInvocation invocation) {
            this.invocation = invocation
        }

        @Post(consumes = MediaType.MULTIPART_FORM_DATA, produces = MediaType.TEXT_PLAIN)
        Publisher<String> post(HttpRequest<?> request) {
            Mono.from(invocation.invoke(new GraphQLInvocationData('{ ping }', null, [:]), request, HttpResponse.<String> ok()))
                    .map { 'application route: ' + it.getData().ping }
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Resolvers {

        String ping() { 'pong' }

    }
}
