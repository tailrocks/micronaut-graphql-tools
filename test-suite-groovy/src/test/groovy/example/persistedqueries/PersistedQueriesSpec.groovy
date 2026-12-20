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
package example.persistedqueries

import io.micronaut.context.ApplicationContext
import io.micronaut.http.HttpRequest
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.runtime.server.EmbeddedServer
import spock.lang.Specification

/**
 * The store bean of the guide example, written in Groovy, serving an allow-list (#1839). The protocols are covered by the library's
 * specs and by the Java and Kotlin suites, which also run natively; only what is specific to Groovy is checked here.
 */
class PersistedQueriesSpec extends Specification {

    static final String QUERY = '{ persistedHello }'
    static final String HASH = '29be089d0cfd58a9272f0238f0291483cf579fb0271a535a173fdf64787e9f41'
    static final String EXTENSIONS = '{"persistedQuery":{"version":1,"sha256Hash":"' + HASH + '"}}'

    private static String post(HttpClient client, String body) {
        client.toBlocking().retrieve(HttpRequest.POST('/graphql', body).contentType(MediaType.APPLICATION_JSON), String)
    }

    void "an allow-list from a store bean runs only its queries"() {
        given:
        Map<String, Object> properties = ['micronaut.server.port': -1, 'micronaut.graphql.tools.persisted-queries.mode': 'allow-list']
        def server = ApplicationContext.run(EmbeddedServer, properties,
                PersistedQueryFixtures.ENVIRONMENT, PersistedQueryFixtures.STORE_ENVIRONMENT)
        def client = server.applicationContext.createBean(HttpClient, server.URL)

        when:
        def known = post(client, '{"extensions":' + EXTENSIONS + '}')
        def unknown = post(client, '{"query":"' + QUERY + '"}')

        then:
        known.contains('"persistedHello":"world"')
        unknown.contains('PERSISTED_QUERY_NOT_ALLOWED')

        cleanup:
        client?.close()
        server?.close()
    }
}
