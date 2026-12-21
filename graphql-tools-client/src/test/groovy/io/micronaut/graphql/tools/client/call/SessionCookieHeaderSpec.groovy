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
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.GraphQLSession.Cookie
import io.micronaut.graphql.tools.client.builder.ScriptedGraphQLServer
import io.micronaut.graphql.tools.client.internal.CookieJarSpec.Ticking
import io.micronaut.http.MutableHttpRequest
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.time.Duration
import java.time.Instant
import java.util.function.Consumer

/**
 * The cookie header of a session: it is the header that a call to the endpoint of the session sends at that moment, on a session of a
 * client from the builder and on one of an injected client, because the call and the accessor read the cookies of the session by the
 * same rules.
 */
class SessionCookieHeaderSpec extends Specification {

    @Shared @AutoCleanup ScriptedGraphQLServer server = new ScriptedGraphQLServer()
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run(['micronaut.http.services.scripted.url': server.base()])
    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @Shared SessionClients injected = context.getBean(SessionClients)
    @Shared List<GraphQLHttpClient.Managed> built = []

    Ticking clock = new Ticking()

    def cleanupSpec() {
        built*.close()
    }

    def setup() {
        server.requests().clear()
    }

    private GraphQLSession session(String flavor, List<Cookie> cookies = []) {
        if (flavor == 'injected') {
            return injected.http.newSession(cookies)
        }
        GraphQLHttpClient.Managed client = GraphQLHttpClient.builder().endpoint(URI.create("${server.base()}/graphql"))
                .objectMapper(mapper).sessionClock(clock).build()
        built << client
        client.newSession(cookies)
    }

    private static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().document('query Lookup { a }').operationName('Lookup').build()
    }

    private static Consumer<MutableHttpRequest<?>> setCookies(String... cookies) {
        { MutableHttpRequest<?> http -> cookies.each { http.headers.add('X-Set-Cookie', it) } } as Consumer<MutableHttpRequest<?>>
    }

    /** The Cookie header of a call, or null when the call sent none. */
    private String sentBy(GraphQLSession session) {
        session.executeBlocking(query())
        def values = server.last().get('cookie')
        assert values == null || values.size() == 1
        values == null ? null : values[0]
    }

    void "a session without cookies has no cookie header, and a call sends none"() {
        given:
        def session = session(flavor)

        expect:
        session.cookieHeader() == null
        sentBy(session) == null

        where:
        flavor << ['builder', 'injected']
    }

    void "the cookie header of a #flavor session is what the next call sends, for cookies of every path"() {
        given:
        def session = session(flavor)
        session.addCookie(Cookie.of('root', '1'))
        session.addCookie(Cookie.of('exact', '2', '/graphql'))
        session.addCookie(Cookie.of('deeper', '3', '/graphql/deeper'))
        session.addCookie(Cookie.of('other', '4', '/other'))
        session.addCookie(Cookie.of('prefix', '5', '/graph'))

        expect: "the cookies whose path is a prefix of the path of the endpoint, the longest path first"
        session.cookieHeader() == 'exact=2; root=1'
        sentBy(session) == 'exact=2; root=1'
        session.getCookies().size() == 5

        where:
        flavor << ['builder', 'injected']
    }

    void "cookies of the same path are in the order in which they were stored, and a replaced cookie keeps its place"() {
        given:
        def session = session('builder')
        session.addCookie(Cookie.of('a', '1'))
        session.addCookie(Cookie.of('b', '2'))
        session.addCookie(Cookie.of('c', '3', '/graphql'))

        expect:
        session.cookieHeader() == 'c=3; a=1; b=2'

        when:
        session.addCookie(Cookie.of('a', 'changed'))

        then:
        session.cookieHeader() == 'c=3; a=changed; b=2'
        sentBy(session) == 'c=3; a=changed; b=2'
    }

    void "a cookie that a response set is in the cookie header of a #flavor session"() {
        given:
        def session = session(flavor)

        when:
        session.executeBlocking(query(), setCookies('sid=abc; Path=/', 'theme=dark; Path=/graphql; HttpOnly', 'elsewhere=1; Path=/other'))

        then:
        session.cookieHeader() == 'theme=dark; sid=abc'
        sentBy(session) == 'theme=dark; sid=abc'

        where:
        flavor << ['builder', 'injected']
    }

    void "a cookie is left out of the cookie header and of a call once its expiry has passed, on the clock of the session"() {
        given:
        def session = session('builder')
        session.addCookie(Cookie.of('short', '1').expiringAt(clock.now.plusSeconds(60)))
        session.addCookie(Cookie.of('long', '2').expiringAt(clock.now.plusSeconds(3600)))
        session.addCookie(Cookie.of('forever', '3'))

        expect:
        session.cookieHeader() == 'short=1; long=2; forever=3'
        sentBy(session) == 'short=1; long=2; forever=3'

        when:
        clock.now = clock.now.plusSeconds(60)

        then: "a cookie expires at its instant, not after it"
        session.cookieHeader() == 'long=2; forever=3'
        sentBy(session) == 'long=2; forever=3'

        when:
        clock.now = clock.now.plusSeconds(7200)

        then:
        session.cookieHeader() == 'forever=3'
        sentBy(session) == 'forever=3'
        session.getCookies()*.name() == ['forever']
    }

    void "an expired cookie that is seeded or added is not in the cookie header of an injected session"() {
        given:
        def session = session('injected', [
                Cookie.of('gone', '1').expiringAt(Instant.now().minus(Duration.ofMinutes(5))),
                Cookie.of('kept', '2').expiringAt(Instant.now().plus(Duration.ofMinutes(5))),
        ])
        session.addCookie(Cookie.of('late', '3').expiringAt(Instant.now().minusSeconds(1)))

        expect:
        session.cookieHeader() == 'kept=2'
        sentBy(session) == 'kept=2'
    }

    void "a cookie with a Domain or Secure attribute follows the rules of a call: the session sends to one endpoint and does not read them"() {
        given:
        def session = session(flavor)

        when:
        session.executeBlocking(query(), setCookies('a=1; Domain=other.example; Path=/', 'b=2; Secure; Path=/'))

        then:
        session.cookieHeader() == 'a=1; b=2'
        sentBy(session) == 'a=1; b=2'

        where:
        flavor << ['builder', 'injected']
    }

    void "removing and clearing cookies changes the cookie header at once"() {
        given:
        def session = session('builder')
        session.addCookie(Cookie.of('a', '1'))
        session.addCookie(Cookie.of('b', '2', '/graphql'))

        when:
        session.removeCookie('b')

        then:
        session.cookieHeader() == 'a=1'
        sentBy(session) == 'a=1'

        when:
        session.clearCookies()

        then:
        session.cookieHeader() == null
        sentBy(session) == null
    }

    void "the cookie header equals the cookie header of a call after every step of a seeded run of changes"() {
        given:
        def session = session('builder')
        def random = new Random(1800L)
        def names = ['a', 'b', 'c', 'd']
        def paths = ['/', '/graphql', '/graphql/deeper', '/other', '/graph', '/graphql/', '/g']
        def mismatches = []
        def sent = 0

        when:
        250.times { step ->
            switch (random.nextInt(8)) {
                case 0..2:
                    def cookie = Cookie.of(names[random.nextInt(4)], "v$step", paths[random.nextInt(paths.size())])
                    session.addCookie(random.nextBoolean() ? cookie : cookie.expiringAt(clock.now.plusSeconds(1 + random.nextInt(120))))
                    break
                case 3:
                    session.removeCookie(names[random.nextInt(4)])
                    break
                case 4:
                    session.removeCookie(names[random.nextInt(4)], paths[random.nextInt(paths.size())])
                    break
                case 5:
                    clock.now = clock.now.plusSeconds(random.nextInt(90))
                    break
                case 6:
                    session.executeBlocking(query(), setCookies("${names[random.nextInt(4)]}=r$step; Path=${paths[random.nextInt(paths.size())]}".toString(),
                            "${names[random.nextInt(4)]}=s$step; Max-Age=${1 + random.nextInt(90)}".toString()))
                    break
                default:
                    if (random.nextInt(10) == 0) {
                        session.clearCookies()
                    }
            }
            def expected = session.cookieHeader()
            def actual = sentBy(session)
            sent++
            if (expected != actual) {
                mismatches << "step $step: cookieHeader() = $expected, the call sent $actual"
            }
        }

        then:
        mismatches == []
        sent == 250
    }
}
