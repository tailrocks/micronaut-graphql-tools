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

/** A {@code FieldComplexityCalculator} bean weights the complexity limit, and a {@code GraphQLProtectionListener} bean hears the numbers. */
class ProtectionExtensionsSpec extends Specification {

    def 'a calculator weights the limit and a listener hears the numbers'() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer,
                ['micronaut.server.port': -1, 'micronaut.graphql.tools.protection.max-complexity': 10],
                ProtectionExtensionsFactory.ENVIRONMENT)
        HttpClient client = server.applicationContext.createBean(HttpClient, server.URL)
        MeasurementLog log = server.applicationContext.getBean(MeasurementLog)

        when: '1 + 2 * 1 is within the limit, 1 + 50 * 1 is over it, a page size of Integer.MAX_VALUE is capped and rejected, a chain of fragments that expands to 2^15 fields (under the 100,000 that graphql-java 26 allows) is rejected, and a field without a limit costs 1 and its children'
        String small = post(client, 'query Small { recentBooks(limit: 2) { id } }')
        String large = post(client, 'query Large { recentBooks(limit: 50) { id } }')
        String huge = post(client, 'query Huge { recentBooks(limit: 2147483647) { id } }')
        String chain = 'query Chain { ...F0 }' + (0..<14).collect { " fragment F${it} on Query { ...F${it + 1} ...F${it + 1} }" }.join('') +
                ' fragment F14 on Query { allBooks { id } }'
        String expanded = post(client, chain)
        String shelf = post(client, 'query Shelf { allBooks { id } }')

        then:
        small.contains('"recentBooks"')
        !large.contains('"data"')
        large.contains('51')
        !huge.contains('"data"')
        !expanded.contains('"data"')
        expanded.contains('expands to more than')
        shelf.contains('"allBooks"')
        log.lines() == ['measured Small depth=2 complexity=3',
                        'measured Large depth=2 complexity=51',
                        'rejected Large max-complexity=10',
                        'measured Huge depth=2 complexity=1048576',
                        'rejected Huge max-complexity=10',
                        'measured Shelf depth=2 complexity=2']

        cleanup:
        client?.close()
        server?.close()
    }

    private static String post(HttpClient client, String query) {
        client.toBlocking().retrieve(
                HttpRequest.POST('/graphql', [query: query]).contentType(MediaType.APPLICATION_JSON), String)
    }

}
