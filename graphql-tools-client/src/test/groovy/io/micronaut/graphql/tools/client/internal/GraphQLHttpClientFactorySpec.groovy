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

import io.micronaut.context.ApplicationContext
import io.micronaut.context.BeanProvider
import io.micronaut.context.exceptions.NoSuchBeanException
import io.micronaut.graphql.tools.client.declarative.StubClient
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.graphql.tools.client.internal.ws.SubscriptionTransports
import io.micronaut.http.client.HttpClientRegistry
import io.micronaut.inject.InjectionPoint
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

/**
 * The client that the container creates for an injection point. A context that has no WebSocket client registry bean, such as one with
 * the JDK HTTP client alone, has no {@link SubscriptionTransports}: Netty is on the class path of the specs, so the missing bean is the
 * provider that the factory is given here.
 */
class GraphQLHttpClientFactorySpec extends Specification {

    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run(['micronaut.http.services.decl.url': 'http://localhost:1'])

    private def clientWith(BeanProvider<SubscriptionTransports> transports) {
        def injectionPoint = Stub(InjectionPoint) {
            getAnnotationMetadata() >> context.getBeanDefinition(StubClient).annotationMetadata
        }
        def assembler = new ClientAssembler(context.getBean(HttpClientRegistry), context.getBean(GraphQLCodec),
                context.getBean(GraphQLClientConfiguration), context.getBean(ServiceEndpoints), transports)
        new GraphQLHttpClientFactory().graphQLHttpClient(injectionPoint, assembler, [])
    }

    void "a session of a client in a context without the subscription transport refuses a WebSocket and says so"() {
        given:
        def transports = Stub(BeanProvider) {
            isPresent() >> false
            get() >> { throw new NoSuchBeanException(SubscriptionTransports) }
        }
        def client = clientWith(transports)

        when:
        client.newSession().webSocket()

        then:
        def e = thrown(IllegalStateException)
        e.message.startsWith('This client has no WebSocket transport')
        e.message.contains('inject it with @GraphQLClient')
    }
}
