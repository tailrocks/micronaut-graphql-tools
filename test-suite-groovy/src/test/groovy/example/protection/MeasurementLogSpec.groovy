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
package example.protection

import io.micronaut.context.ApplicationContext
import io.micronaut.http.HttpRequest
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.runtime.server.EmbeddedServer
import spock.lang.Specification

/** A {@code GraphQLProtectionListener} bean hears what each operation measures and what a limit rejects. */
class MeasurementLogSpec extends Specification {

    def 'a listener hears the numbers and the rejection'() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer,
                ['micronaut.server.port': -1, 'micronaut.graphql.tools.protection.max-complexity': 2], MeasurementLog.ENVIRONMENT)
        HttpClient client = server.applicationContext.createBean(HttpClient, server.URL)

        when:
        post(client, 'query Small { allBooks { id } }')
        String large = post(client, 'query Large { allBooks { id title } }')

        then:
        !large.contains('"data"')
        server.applicationContext.getBean(MeasurementLog).lines() == ['measured Small depth=2 complexity=2',
                                                                      'measured Large depth=2 complexity=3',
                                                                      'rejected Large max-complexity=2']

        cleanup:
        client?.close()
        server?.close()
    }

    private static String post(HttpClient client, String query) {
        client.toBlocking().retrieve(
                HttpRequest.POST('/graphql', [query: query]).contentType(MediaType.APPLICATION_JSON), String)
    }

}
