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
import spock.lang.AutoCleanup
import spock.lang.Shared

/**
 * The registry of clients by service id or URL: one client for a key, the transport resolution of an injected client, and the
 * observers and filters of the application.
 */
class GraphQLHttpClientsSpec extends ClientServerSpec {

    @Shared @AutoCleanup ApplicationContext context = start(['registry.filter': 'true', 'registry.observer': 'true'])

    // a getter, not a shared field, so that a context without the registry fails each feature and not the whole spec
    GraphQLHttpClients getClients() {
        context.getBean(GraphQLHttpClients)
    }

    void "a key is one client"() {
        expect:
        clients.forService('shop-a').is(clients.forService('shop-a'))
        clients.forService('shop-a', '/admin/graphql.json').is(clients.forService('shop-a', '/admin/graphql.json'))
    }

    void "the default endpoint and /graphql are one key, with or without slashes"() {
        expect:
        clients.forService('shop-a').is(clients.forService('shop-a', endpoint))

        where:
        endpoint << ['/graphql', 'graphql', '//graphql']
    }

    void "a service id and a URL are trimmed, and the trailing slash of a URL is not a key"() {
        expect:
        clients.forService(' shop-a ').is(clients.forService('shop-a'))
        clients.forService("http://localhost:$port/").is(clients.forService("http://localhost:$port"))
    }

    void "different keys are different clients"() {
        expect:
        !clients.forService('shop-a').is(clients.forService('shop-b'))
        !clients.forService('shop-a').is(clients.forService('shop-a', '/other'))
        !clients.forService('shop-a').is(clients.forService("http://localhost:$port"))
    }

    void "each client requests its endpoint under the base path of its service"() {
        expect:
        pathOf(clients.forService(*args)) == path

        where:
        args                                  || path
        ['shop-a']                            || '/graphql'
        ['shop-a', '/admin/api/graphql.json'] || '/admin/api/graphql.json'
        ['shop-b']                            || '/shops/b/graphql'
        ['shop-b', 'admin/graphql.json']      || '/shops/b/admin/graphql.json'
    }

    void "a URL needs no configuration, and its path is the base path"() {
        expect:
        pathOf(clients.forService("http://localhost:$port")) == '/graphql'
        pathOf(clients.forService("http://localhost:$port/shops/foo")) == '/shops/foo/graphql'
        pathOf(clients.forService("http://localhost:$port/shops/foo", '/admin')) == '/shops/foo/admin'
    }

    void "a registry client is the client that an injection point gets"() {
        given:
        def injected = context.getBean(Injections.Annotated).first

        expect:
        pathOf(clients.forService('shop-a')) == pathOf(injected)
        !clients.forService('shop-a').is(injected)
    }

    void "the client filters of a service id apply to its registry clients"() {
        when:
        clients.forService('shop-a').executeBlocking(query())

        then:
        seen.last().shop() == 'a'

        when:
        clients.forService('shop-b').executeBlocking(query())

        then:
        seen.last().shop() == null
    }

    void "the observers of the application see the calls of a registry client"() {
        given:
        def observer = context.getBean(RecordingObserver)
        int before = observer.ended().size()

        when:
        clients.forService('shop-a', '/observed').executeBlocking(query())

        then:
        observer.ended().size() == before + 1
        observer.ended().last() == 'QUERY Probe SUCCESS'
    }

    void "the observers see the HTTP response of a registry client, an error status included"() {
        given:
        def observer = context.getBean(RecordingObserver)
        int before = observer.statuses().size()

        when:
        clients.forService('shop-a', '/observed').executeBlocking(query())
        clients.forService('shop-a', '/observed/failing').executeBlocking(query())

        then:
        observer.statuses().drop(before) == [200, 503]
        observer.ended().takeRight(2) == ['QUERY Probe SUCCESS', 'QUERY Probe ERROR']
    }

    void "a service whose URL has a path is a configuration error, and nothing is cached for it"() {
        when:
        clients.forService('bad')

        then:
        def first = thrown(ConfigurationException)
        first.message == MOVE

        when:
        clients.forService('bad')

        then:
        thrown(ConfigurationException)
    }

    void "an argument that is null or blank is rejected"() {
        when:
        clients.forService(*args)

        then:
        thrown(type)

        where:
        args             || type
        [null]           || NullPointerException
        ['']             || IllegalArgumentException
        ['  ']           || IllegalArgumentException
        ['shop-a', null] || NullPointerException
        ['shop-a', '']   || IllegalArgumentException
        ['shop-a', ' ']  || IllegalArgumentException
    }
}
