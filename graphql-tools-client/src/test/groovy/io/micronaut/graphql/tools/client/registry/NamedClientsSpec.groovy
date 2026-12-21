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
package io.micronaut.graphql.tools.client.registry

import io.micronaut.context.ApplicationContext
import io.micronaut.context.exceptions.ConfigurationException
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.inject.qualifiers.Qualifiers
import spock.lang.AutoCleanup
import spock.lang.Shared

import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * The clients that {@code micronaut.graphql.tools.client.clients.<name>} configures: injected with {@code @Named}, resolved behind a
 * provider, and the same client as the registry returns for the same key.
 */
class NamedClientsSpec extends ClientServerSpec {

    private static final String PREFIX = 'micronaut.graphql.tools.client.clients.'
    private static final String FAILURE = 'A GraphQLHttpClient needs a target: inject it with @GraphQLClient("<service id>"), ' +
            'for example @Inject @GraphQLClient("books") GraphQLHttpClient client; or with @Named("<name>") for a client that ' +
            'micronaut.graphql.tools.client.clients.<name> configures; or call GraphQLHttpClients.forService("<service id or URL>") ' +
            'when the target is known at run time, also behind a Provider or a BeanProvider'

    @Shared @AutoCleanup ApplicationContext context = start([
            'registry.filter'                : 'true',
            'registry.observer'              : 'true',
            (PREFIX + 'shop-a.service-id')   : 'shop-a',
            (PREFIX + 'shop-b.service-id')   : 'shop-b',
            (PREFIX + 'shop-b.endpoint')     : 'admin/graphql.json',
            (PREFIX + 'shop-strict.service-id')         : 'shop-a',
            (PREFIX + 'shop-strict.endpoint')           : '/failing',
            (PREFIX + 'shop-strict.fail-on-error-status'): true,
            (PREFIX + 'shop-lenient.service-id')        : 'shop-a',
            (PREFIX + 'shop-lenient.endpoint')          : '/failing',
            (PREFIX + 'shop-slow.service-id')           : 'shop-a',
            (PREFIX + 'shop-slow.endpoint')             : '/slow',
            (PREFIX + 'tenant-url.url')      : "http://localhost:$port",
            (PREFIX + 'tenant-url.endpoint') : '/tenant/graphql',
    ])

    // a getter, not a shared field, so that a context without the registry fails each feature and not the whole spec
    GraphQLHttpClients getClients() {
        context.getBean(GraphQLHttpClients)
    }

    private GraphQLHttpClient named(String name) {
        context.getBean(GraphQLHttpClient, Qualifiers.byName(name))
    }

    void "a named client is injected with @Named and calls its endpoint"() {
        expect:
        pathOf(context.getBean(Injections.Direct).client) == '/graphql'
        pathOf(named('shop-b')) == '/shops/b/admin/graphql.json'
        pathOf(context.getBean(Injections.Urls).client) == '/tenant/graphql'
    }

    void "a named client resolves behind a Provider and behind a BeanProvider"() {
        given:
        def direct = context.getBean(Injections.Direct).client

        expect:
        context.getBean(Injections.Lazy).provider.get().is(direct)
        context.getBean(Injections.Beans).provider.get().is(direct)
        pathOf(context.getBean(Injections.Lazy).provider.get()) == '/graphql'
    }

    void "a named client is the client of the registry for the same key"() {
        expect:
        named('shop-a').is(clients.forService('shop-a'))
        named('shop-b').is(clients.forService('shop-b', '/admin/graphql.json'))
        named('shop-lenient').is(clients.forService('shop-a', '/failing'))
        named('tenant-url').is(clients.forService("http://localhost:$port", 'tenant/graphql'))
    }

    void "a client that fails on an error status is a key of its own"() {
        expect:
        !named('shop-strict').is(named('shop-lenient'))
        !named('shop-strict').is(clients.forService('shop-a', '/failing'))
        named('shop-strict').is(named('shop-strict'))
    }

    void "fail-on-error-status is honoured by a named client"() {
        when:
        def lenient = named('shop-lenient').executeBlocking(query())

        then:
        lenient.httpResponse().code() == 503
        lenient.errors()*.message() == ['overloaded']

        when:
        named('shop-strict').executeBlocking(query())

        then:
        def e = thrown(GraphQLTransportException)
        e.status == 503
        e.response.errors()*.message() == ['overloaded']
    }

    void "the filters and the observers of the application apply to a named client"() {
        given:
        def observer = context.getBean(RecordingObserver)
        int before = observer.ended().size()

        when:
        named('shop-a').executeBlocking(query())

        then:
        seen.last().shop() == 'a'
        observer.ended().size() == before + 1
        observer.ended().last() == 'QUERY Probe SUCCESS'
    }

    void "the deadline of a call applies to #how"() {
        given:
        def client = how == 'a named client' ? named('shop-slow') : clients.forService('shop-a', '/slow')
        def request = GraphQLRequest.builder().document('{ a }').timeout(Duration.ofMillis(500)).build()

        when:
        long start = System.nanoTime()
        client.executeBlocking(request)

        then:
        def e = thrown(GraphQLTransportException)
        e.timeout
        e.code == 'transport-timeout'
        e.message.contains('PT0.5S')
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 4_000

        where:
        how << ['a named client', 'a client of the registry']
    }

    void "a session of #how refuses a WebSocket, because the client has no WebSocket transport"() {
        given:
        def client = how == 'a named client' ? named('shop-a') : clients.forService('shop-a')

        when:
        client.newSession().webSocket()

        then:
        def e = thrown(IllegalStateException)
        e.message.startsWith('This client has no WebSocket transport')

        where:
        how << ['a named client', 'a client of the registry']
    }

    void "an injection point of @GraphQLClient is unchanged by the named clients"() {
        given:
        def annotated = context.getBean(Injections.Annotated)

        expect:
        !annotated.first.is(annotated.second)
        !annotated.first.is(named('shop-a'))
        pathOf(annotated.first) == '/graphql'
        pathOf(annotated.second) == '/graphql'
    }

    void "an injection point with no annotation fails with a message that names the three ways, and is not ambiguous"() {
        when:
        context.getBean(Injections.Unqualified)

        then:
        def e = thrown(Exception)
        causes(e).any { it instanceof ConfigurationException && it.message == FAILURE }
        !causes(e).any { it instanceof io.micronaut.context.exceptions.NonUniqueBeanException }
    }

    void "a provider with no annotation fails when it is asked, with the same message"() {
        when:
        context.getBean(provider).provider.get()

        then:
        def e = thrown(Exception)
        causes(e).any { it instanceof ConfigurationException && it.message == FAILURE }

        where:
        provider << [Injections.UnqualifiedProvider, Injections.UnqualifiedBeans]
    }
}
