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
package io.micronaut.graphql.tools.client.call

import io.micronaut.context.ApplicationContext
import io.micronaut.context.env.PropertySource
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.GraphQLSession.Cookie
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.graphql.tools.client.internal.CookieJarSpec.Ticking
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.serde.ObjectMapper
import reactor.core.publisher.Mono
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.util.function.Consumer

class GraphQLSessionSpec extends Specification {

    @Shared @AutoCleanup EmbeddedServer serving = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1])
    @Shared @AutoCleanup ApplicationContext context = serving.applicationContext.tap {
        it.environment.addPropertySource(PropertySource.of(['micronaut.http.services.stub.url': "http://localhost:${serving.port}"]))
    }

    @Shared Clients clients = context.getBean(Clients)
    @Shared StubController server = context.getBean(StubController)

    private static Consumer setCookies(String... cookies) {
        { req -> cookies.each { req.header('X-Set-Cookie', it) } } as Consumer
    }

    private static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().document('{ a }').build()
    }

    private String cookieSent(GraphQLSession session) {
        session.executeBlocking(query())
        server.last().headers().get('cookie')?.join('|')
    }

    void "a cookie that one response sets is sent on the next call"() {
        given:
        def session = clients.stub.newSession()

        when:
        session.executeBlocking(query(), setCookies('sid=abc; Path=/'))

        then:
        cookieSent(session) == 'sid=abc'
        session.getCookies()*.name() == ['sid']
    }

    void "the async, reactive and blocking variants all store and replay cookies"() {
        given:
        def session = clients.stub.newSession()

        when:
        session.executeAsync(query(), setCookies('a=1')).join()
        Mono.from(session.execute(query(), setCookies('b=2'))).block()

        then:
        cookieSent(session) == 'a=1; b=2'
    }

    void "a cookie is stored before the future completes, so a continuation sees it"() {
        given:
        def session = clients.stub.newSession()

        expect:
        session.executeAsync(query(), setCookies('sid=abc')).thenApply { session.getCookies().size() }.join() == 1
    }

    void "the shared client never keeps cookies, and two sessions do not see each other's"() {
        given:
        def first = clients.stub.newSession()
        def second = clients.stub.newSession()

        when:
        clients.stub.executeBlocking(query(), setCookies('shared=1'))
        first.executeBlocking(query(), setCookies('mine=1'))

        then:
        cookieSent(first) == 'mine=1'
        cookieSent(second) == null
        clients.stub.executeBlocking(query())
        server.last().headers().get('cookie') == null
    }

    void "a session started from a session is independent"() {
        given:
        def first = clients.stub.newSession()
        first.executeBlocking(query(), setCookies('sid=abc'))

        expect:
        cookieSent(first.newSession()) == null
    }

    void "the path of a cookie is honoured against the endpoint path"() {
        given:
        def session = clients.stub.newSession()

        when:
        session.executeBlocking(query(), setCookies('root=1; Path=/', 'exact=2; Path=/graphql', 'other=3; Path=/other', 'prefix=4; Path=/graph'))

        then:
        cookieSent(session) == 'exact=2; root=1'
    }

    void "a cookie without a path takes the directory of the endpoint"() {
        given:
        def session = clients.stub.newSession()

        when:
        session.executeBlocking(query(), setCookies('sid=abc'))

        then:
        session.getCookies()*.path() == ['/']
    }

    void "a cookie that a response expires is removed"() {
        given:
        def session = clients.stub.newSession()
        session.executeBlocking(query(), setCookies('a=1', 'b=2', 'c=3'))

        when:
        session.executeBlocking(query(), setCookies('a=; Max-Age=0', 'b=x; Expires=Thu, 01 Jan 1970 00:00:00 GMT'))

        then:
        cookieSent(session) == 'c=3'
    }

    void "a cookie of the same name and path is replaced"() {
        given:
        def session = clients.stub.newSession()
        session.executeBlocking(query(), setCookies('sid=old'))
        session.executeBlocking(query(), setCookies('sid=new'))

        expect:
        cookieSent(session) == 'sid=new'
    }

    void "a cookie expires by its Max-Age, measured on the clock of the client"() {
        given:
        def clock = new Ticking()
        def client = GraphQLHttpClient.builder()
                .endpoint(URI.create("http://localhost:${serving.port}/graphql"))
                .objectMapper(context.getBean(ObjectMapper))
                .sessionClock(clock)
                .build()
        def session = client.newSession()
        session.executeBlocking(query(), setCookies('sid=abc; Max-Age=1'))

        expect:
        cookieSent(session) == 'sid=abc'

        when:
        clock.now = clock.now.plusMillis(999)

        then:
        cookieSent(session) == 'sid=abc'

        when:
        clock.now = clock.now.plusMillis(1)

        then:
        cookieSent(session) == null
        session.getCookies().isEmpty()

        cleanup:
        client?.close()
    }

    void "the fixed headers are sent on every call, and a customizer can override them"() {
        given:
        def session = clients.stub.newSession([ 'X-Tenant': 'one', 'X-Other': 'a' ])

        when:
        session.executeBlocking(query())

        then:
        server.last().headers().get('x-tenant') == ['one']

        when:
        session.executeBlocking(query(), { it.headers.set('X-Tenant', 'two') } as Consumer)

        then:
        server.last().headers().get('x-tenant') == ['two']
        server.last().headers().get('x-other') == ['a']
    }

    void "the cookies of a failed call are stored too, and clearCookies forgets them"() {
        given:
        def session = clients.stub.newSession()

        when:
        session.executeBlocking(query(), { it.header('X-Status', '500').header('X-Set-Cookie', 'sid=abc') } as Consumer)

        then:
        session.getCookies()*.name() == ['sid']

        when:
        session.clearCookies()

        then:
        session.getCookies().empty
    }

    void "a session of a client that fails on an error status throws on a 503 with a GraphQL body and still stores its cookies"() {
        given:
        def session = clients.strict.newSession()

        when:
        session.executeBlocking(query(), { it.header('X-Status', '503').header('X-Kind', 'errors').header('X-Set-Cookie', 'sid=abc') } as Consumer)

        then:
        def e = thrown(GraphQLTransportException)
        e.status == 503
        session.getCookies()*.name() == ['sid']
        cookieSent(session) == 'sid=abc'
    }

    void "seeded cookies are sent on the first call, by path"() {
        given:
        def session = clients.stub.newSession([Cookie.of('sid', 'abc'), Cookie.of('scoped', '1', '/graphql'), Cookie.of('other', '2', '/other')])

        expect:
        session.getCookies()*.name() == ['sid', 'scoped', 'other']
        cookieSent(session) == 'scoped=1; sid=abc'
    }

    void "a response cookie overrides a seeded one of the same name and path"() {
        given:
        def session = clients.stub.newSession([Cookie.of('sid', 'seeded')])

        when:
        session.executeBlocking(query(), setCookies('sid=fresh; Path=/'))

        then:
        cookieSent(session) == 'sid=fresh'
        session.getCookies()*.value() == ['fresh']
    }

    void "a response can expire a seeded cookie"() {
        given:
        def session = clients.stub.newSession([Cookie.of('sid', 'seeded'), Cookie.of('keep', '1')])

        when:
        session.executeBlocking(query(), setCookies('sid=; Max-Age=0'))

        then:
        cookieSent(session) == 'keep=1'
    }

    void "sessions seeded differently do not see each other's cookies"() {
        given:
        def first = clients.stub.newSession([Cookie.of('sid', 'one')])
        def second = clients.stub.newSession([Cookie.of('sid', 'two')])
        def bare = clients.stub.newSession()

        when:
        first.executeBlocking(query(), setCookies('extra=1'))

        then:
        cookieSent(first) == 'sid=one; extra=1'
        cookieSent(second) == 'sid=two'
        cookieSent(bare) == null
        cookieSent(clients.stub.newSession()) == null
    }

    void "a seeded cookie is copied, kept after clearCookies only until cleared, and not passed to a new session"() {
        given:
        def seed = [Cookie.of('sid', 'abc')]
        def session = clients.stub.newSession(seed)

        expect:
        cookieSent(session.newSession()) == null
        cookieSent(session) == 'sid=abc'

        when:
        session.clearCookies()

        then:
        cookieSent(session) == null
    }

    void "a seeded cookie with an expiry in the past is not sent"() {
        given:
        def session = clients.stub.newSession([Cookie.of('gone', '1').expiringAt(java.time.Instant.parse('2000-01-01T00:00:00Z')), Cookie.of('here', '1')])

        expect:
        cookieSent(session) == 'here=1'
    }

    void "fixed headers and seeded cookies can start a session together"() {
        given:
        def session = clients.stub.newSession(['X-Tenant': 'one'], [Cookie.of('sid', 'abc')])

        when:
        def sent = cookieSent(session)

        then:
        sent == 'sid=abc'
        server.last().headers().get('x-tenant') == ['one']
    }

    void "an invalid seeded cookie is rejected"() {
        when:
        clients.stub.newSession([cookie])

        then:
        thrown(IllegalArgumentException)

        where:
        cookie << [Cookie.of('', 'v'), Cookie.of('a b', 'v'), Cookie.of('a=b', 'v'), Cookie.of('a', 'x;y'), Cookie.of('a', 'x\r\ny'),
                   Cookie.of('a', 'v', 'relative'), null]
    }

    void "an added cookie is sent on the next call and replaces one of its name and path in place"() {
        given:
        def session = clients.stub.newSession([Cookie.of('a', '1'), Cookie.of('b', '2')])

        when:
        session.addCookie(Cookie.of('a', 'new'))
        session.addCookie(Cookie.of('scoped', '1', '/graphql'))

        then:
        cookieSent(session) == 'scoped=1; a=new; b=2'
        session.getCookies()*.name() == ['a', 'b', 'scoped']
    }

    void "a removed cookie is no longer sent, by name or by name and path"() {
        given:
        def session = clients.stub.newSession([Cookie.of('a', '1'), Cookie.of('a', '2', '/graphql'), Cookie.of('b', '3')])

        when:
        session.removeCookie('a', '/graphql')

        then:
        cookieSent(session) == 'a=1; b=3'

        when:
        session.removeCookie('missing')
        session.removeCookie('a')

        then:
        cookieSent(session) == 'b=3'
    }

    void "an invalid added cookie throws and the session is unchanged"() {
        given:
        def session = clients.stub.newSession([Cookie.of('keep', '1')])

        when:
        session.addCookie(Cookie.of('a b', 'v'))

        then:
        thrown(IllegalArgumentException)
        cookieSent(session) == 'keep=1'
    }

    void "an added cookie that has expired is not sent"() {
        given:
        def session = clients.stub.newSession([Cookie.of('a', '1')])

        when:
        session.addCookie(Cookie.of('a', '2').expiringAt(java.time.Instant.parse('2000-01-01T00:00:00Z')))

        then:
        cookieSent(session) == null
    }

    void "calls that run while another thread adds and removes cookies each send a consistent set"() {
        given:
        def session = clients.stub.newSession([Cookie.of('base', '1')])
        def stop = new java.util.concurrent.atomic.AtomicBoolean()
        def writer = Thread.start {
            while (!stop.get()) {
                session.addCookie(Cookie.of('x', '1'))
                session.addCookie(Cookie.of('y', '1'))
                session.removeCookie('x')
                session.removeCookie('y')
            }
        }

        when:
        def sent = (1..50).collect { cookieSent(session) } as Set

        then:
        sent.every { it in ['base=1', 'base=1; x=1', 'base=1; x=1; y=1', 'base=1; y=1'] }

        cleanup:
        stop.set(true)
        writer.join()
    }

    void "a call sends the cookies stored when its header snapshot was taken, not those stored later"() {
        given: 'a call held after its snapshot by a customizer, which runs after the session wrote the Cookie header'
        def session = clients.stub.newSession([Cookie.of('a', '1'), Cookie.of('b', '2')])
        def snapshotTaken = new java.util.concurrent.CountDownLatch(1)
        def release = new java.util.concurrent.CountDownLatch(1)
        Consumer hold = { req ->
            snapshotTaken.countDown()
            assert release.await(30, java.util.concurrent.TimeUnit.SECONDS)
        } as Consumer
        def failure = new java.util.concurrent.atomic.AtomicReference<Throwable>()
        def call = Thread.start {
            try {
                session.executeBlocking(query(), hold)
            } catch (Throwable e) {
                failure.set(e)
            }
        }
        assert snapshotTaken.await(30, java.util.concurrent.TimeUnit.SECONDS)

        when: 'another thread adds one cookie and removes another between the snapshot and the send'
        Thread.start {
            session.addCookie(Cookie.of('c', '3'))
            session.removeCookie('a')
        }.join()
        release.countDown()
        call.join()

        then: 'the call sent the set stored at its snapshot'
        failure.get() == null
        server.last().headers().get('cookie')?.join('|') == 'a=1; b=2'

        and: 'the session holds the later set and the next call sends it'
        cookieSent(session) == 'b=2; c=3'
    }

    void "a call that starts after a mutation sends the mutated set"() {
        given:
        def session = clients.stub.newSession([Cookie.of('a', '1'), Cookie.of('b', '2')])

        when:
        Thread.start {
            session.addCookie(Cookie.of('c', '3'))
            session.removeCookie('a')
        }.join()

        then:
        cookieSent(session) == 'b=2; c=3'
    }
}
