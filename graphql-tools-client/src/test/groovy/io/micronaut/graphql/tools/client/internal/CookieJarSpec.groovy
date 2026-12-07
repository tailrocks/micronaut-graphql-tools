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

import io.micronaut.graphql.tools.client.GraphQLSession.Cookie
import spock.lang.Specification

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class CookieJarSpec extends Specification {

    static class Ticking extends Clock {
        Instant now = Instant.parse('2030-01-01T00:00:00Z')

        ZoneOffset getZone() { ZoneOffset.UTC }

        Clock withZone(java.time.ZoneId zone) { this }

        Instant instant() { now }
    }

    Ticking clock = new Ticking()
    CookieJar jar = new CookieJar(clock, CookieJar.Limits.DEFAULT)

    void "a new cookie evicts the oldest, and replacement keeps its position"() {
        given:
        jar = new CookieJar(clock, new CookieJar.Limits(2, 4096))
        jar.store(['a=1', 'b=2'], '/graphql')

        when:
        jar.store(['a=updated'], '/graphql')

        then:
        jar.header('/graphql') == 'a=updated; b=2'

        when:
        jar.store(['c=3'], '/graphql')

        then:
        jar.header('/graphql') == 'b=2; c=3'
    }

    void "a long value or path is rejected without replacing or evicting a cookie"() {
        given:
        jar = new CookieJar(clock, new CookieJar.Limits(1, 4))
        jar.store(['a=é'], '/graphql')

        when:
        jar.store(['a=éé', 'b=3; Path=/long'], '/graphql')

        then:
        jar.header('/graphql') == 'a=é'
    }

    void "seeds obey the count limit and evict the oldest cookie"() {
        given:
        jar = new CookieJar(clock, new CookieJar.Limits(2, 4096))

        when:
        jar.seed([
                new Cookie('a', '1', '/', null),
                new Cookie('b', '2', '/', null),
                new Cookie('c', '3', '/', null)
        ])

        then:
        jar.header('/graphql') == 'b=2; c=3'
    }

    void "an oversized seed is rejected without replacing or evicting a cookie"() {
        given:
        jar = new CookieJar(clock, new CookieJar.Limits(1, 4))

        when:
        jar.seed([new Cookie('a', '1', '/', null), new Cookie('b', '1234', '/', null)])

        then:
        jar.header('/graphql') == 'a=1'
    }

    void "the seed byte limit counts UTF-8 bytes in the path"() {
        given:
        jar = new CookieJar(clock, new CookieJar.Limits(1, 4))

        when:
        jar.seed([new Cookie('a', '1', '/', null), new Cookie('b', '1', '/é', null)])

        then:
        jar.header('/graphql') == 'a=1'
    }

    void "a seed defaults its path and expires at its deadline"() {
        given:
        Instant expires = clock.now.plusSeconds(60)

        when:
        jar.seed([new Cookie('sid', 'abc', null, expires)])

        then:
        jar.header('/graphql') == 'sid=abc'
        jar.snapshot() == [new Cookie('sid', 'abc', '/', expires)]

        when:
        clock.now = expires

        then:
        jar.header('/graphql') == null
    }

    void "elapsed cookies are removed before a new cookie can evict a live one"() {
        given:
        jar = new CookieJar(clock, new CookieJar.Limits(2, 4096))
        jar.store(['a=1', 'b=2; Max-Age=1'], '/graphql')
        clock.now = clock.now.plusSeconds(1)

        when:
        jar.store(['c=3'], '/graphql')

        then:
        jar.header('/graphql') == 'a=1; c=3'
    }

    void "a Max-Age cookie is sent until its expiry and then dropped"() {
        when:
        jar.store(['sid=abc; Max-Age=60'], '/graphql')

        then:
        jar.header('/graphql') == 'sid=abc'
        jar.snapshot() == [new Cookie('sid', 'abc', '/', clock.now.plusSeconds(60))]

        when:
        clock.now = clock.now.plusSeconds(59)

        then:
        jar.header('/graphql') == 'sid=abc'

        when:
        clock.now = clock.now.plusSeconds(1)

        then:
        jar.header('/graphql') == null
        jar.snapshot().empty
    }

    void "an Expires date sets the expiry, and Max-Age wins over it"() {
        when:
        jar.store(['a=1; Expires=Tue, 01 Jan 2030 00:10:00 GMT', 'b=2; Expires=Tue, 01 Jan 2030 00:10:00 GMT; Max-Age=30'], '/graphql')

        then:
        jar.snapshot()*.expires() == [Instant.parse('2030-01-01T00:10:00Z'), Instant.parse('2030-01-01T00:00:30Z')]
    }

    void "a malformed attribute is ignored and a nameless cookie is not stored"() {
        when:
        jar.store(['a=1; Max-Age=soon; Expires=never; Path=relative', '=x', 'novalue', 'b=2; Secure; HttpOnly; Domain=other.example'], '/graphql')

        then:
        jar.snapshot() == [new Cookie('a', '1', '/', null), new Cookie('b', '2', '/', null)]
    }

    void "the path rules of RFC 6265 apply"() {
        when:
        jar.store(['a=1; Path=/app', 'b=2; Path=/app/', 'c=3; Path=/'], '/graphql')

        then:
        jar.header(requestPath) == expected

        where:
        requestPath    || expected
        '/app'         || 'a=1; c=3'
        '/app/graphql' || 'b=2; a=1; c=3'
        '/apple'       || 'c=3'
        '/graphql'     || 'c=3'
        ''             || 'c=3'
    }

    void "the default path is the directory of the request path"() {
        when:
        jar.store(['a=1'], requestPath)

        then:
        jar.snapshot()*.path() == [expected]

        where:
        requestPath || expected
        '/graphql'  || '/'
        '/api/gql'  || '/api'
        ''          || '/'
    }

    void "the legacy cookie date formats are understood"() {
        when:
        jar.store(['a=1; Expires=' + date], '/graphql')

        then:
        jar.snapshot()*.expires() == [Instant.parse('2031-06-09T10:18:14Z')]

        where:
        date << ['Mon, 09-Jun-2031 10:18:14 GMT', 'Mon, 09-Jun-31 10:18:14 GMT', 'Monday, 09-Jun-31 10:18:14 GMT']
    }

    void "a two-digit year maps 70 to 99 into the 1900s, and the Max-Age grammar is enforced"() {
        when:
        jar.store(['a=1; Expires=Wed, 09-Jun-99 10:18:14 GMT', 'b=1; Max-Age=+0', 'c=1; Max-Age=00', 'd=1; Max-Age=99999999999999999999'], '/graphql')

        then:
        jar.snapshot()*.name() == ['b', 'c', 'd']
        jar.snapshot()*.expires() == [null, null, Instant.MAX]
    }

    void "an added cookie replaces the one of its name and path in place"() {
        given:
        jar.store(['a=1', 'b=2'], '/graphql')

        when:
        jar.add(new Cookie('a', 'new', '/', null))

        then:
        jar.header('/graphql') == 'a=new; b=2'
    }

    void "an added cookie obeys the count limit and evicts the oldest"() {
        given:
        jar = new CookieJar(clock, new CookieJar.Limits(2, 4096))
        jar.store(['a=1', 'b=2'], '/graphql')

        when:
        jar.add(new Cookie('c', '3', null, null))

        then:
        jar.header('/graphql') == 'b=2; c=3'
    }

    void "an oversized added cookie is ignored without evicting a cookie"() {
        given:
        jar = new CookieJar(clock, new CookieJar.Limits(1, 4))
        jar.add(new Cookie('a', '1', '/', null))

        when:
        jar.add(new Cookie('b', '1234', '/', null))

        then:
        jar.header('/graphql') == 'a=1'
    }

    void "an added cookie that has expired removes the one it replaces"() {
        given:
        jar.store(['a=1', 'b=2'], '/graphql')

        when:
        jar.add(new Cookie('a', 'x', '/', clock.now))

        then:
        jar.header('/graphql') == 'b=2'
    }

    void "an added cookie expires at its deadline"() {
        when:
        jar.add(new Cookie('a', '1', '/', clock.now.plusSeconds(5)))

        then:
        jar.header('/graphql') == 'a=1'

        when:
        clock.now = clock.now.plusSeconds(5)

        then:
        jar.header('/graphql') == null
    }

    void "an invalid added cookie throws and changes nothing"() {
        given:
        jar.store(['keep=1'], '/graphql')

        when:
        jar.add(cookie)

        then:
        thrown(IllegalArgumentException)
        jar.header('/graphql') == 'keep=1'

        where:
        cookie << [null, new Cookie('a b', 'v', '/', null), new Cookie('', 'v', '/', null), new Cookie('a', 'x;y', '/', null),
                   new Cookie('a', 'v', 'nope', null)]
    }

    void "removing by name removes the cookies of every path, and an absent name changes nothing"() {
        given:
        jar.store(['a=1; Path=/', 'a=2; Path=/graphql', 'b=3'], '/graphql')

        when:
        jar.remove('missing')

        then:
        jar.snapshot().size() == 3

        when:
        jar.remove('a')

        then:
        jar.header('/graphql') == 'b=3'
    }

    void "removing by name and path removes one cookie, and an absent one changes nothing"() {
        given:
        jar.store(['a=1; Path=/', 'a=2; Path=/graphql'], '/graphql')

        when:
        jar.remove('a', '/other')
        jar.remove('missing', '/')

        then:
        jar.snapshot().size() == 2

        when:
        jar.remove('a', '/graphql')

        then:
        jar.header('/graphql') == 'a=1'

        when:
        jar.remove('a', null)

        then:
        jar.header('/graphql') == null
    }

    void "removing a cookie by an invalid name throws"() {
        when:
        jar.remove(name)

        then:
        thrown(IllegalArgumentException)

        where:
        name << [null, '', 'a b']
    }
}
