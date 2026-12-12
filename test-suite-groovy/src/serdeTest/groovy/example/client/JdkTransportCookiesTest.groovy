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
package example.client

import example.codegen.legacy.model.AllBooksQuery
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import spock.lang.Requires
import spock.lang.Specification

/**
 * The cookies of the library on the JDK HTTP transport: the library's cookie jar is the only store, so a session replays the cookie that a
 * response set once, and a client without a session replays none. The server sets the cookie through the {@code X-Test-Set-Cookie}
 * response filter of {@link LegacyEnvelopeTest}. Runs only when the task selects the JDK transport (serdeTestJdk).
 */
@MicronautTest
@Requires({ System.getProperty('graphql.test.http-client') == 'jdk' })
class JdkTransportCookiesTest extends Specification {

    private static final String SET_COOKIE = 'sid=a; Path=/'

    @Inject
    @GraphQLClient('/')
    GraphQLHttpClient http

    @Inject
    RequestRecorder recorder

    def "a session sends the cookie that a response set exactly once"() {
        given:
        GraphQLSession session = http.newSession()
        def operation = AllBooksQuery.builder().build()

        when:
        session.executeBlocking(operation) { it.header('X-Test-Set-Cookie', SET_COOKIE) }
        session.executeBlocking(operation)

        then:
        recorder.headers('Cookie') == ['sid=a']

        when:
        session.executeBlocking(operation)

        then:
        recorder.headers('Cookie') == ['sid=a']
    }

    def "a client without a session sends no cookie after the server set one"() {
        given:
        def operation = AllBooksQuery.builder().build()

        when:
        http.executeBlocking(operation) { it.header('X-Test-Set-Cookie', SET_COOKIE) }
        http.executeBlocking(operation)

        then:
        recorder.headers('Cookie') == []
    }

}
