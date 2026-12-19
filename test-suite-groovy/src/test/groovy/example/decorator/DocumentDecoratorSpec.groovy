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
package example.decorator

import io.micronaut.context.ApplicationContext
import io.micronaut.http.HttpRequest
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.runtime.server.EmbeddedServer
import spock.lang.Specification

/** A {@code GraphQLDocumentProviderDecorator} bean rejects an operation, and the rejection reaches the HTTP response. */
class DocumentDecoratorSpec extends Specification {

    def 'a decorator rejects an operation on every request'() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1], DocumentDecoratorFactory.ENVIRONMENT)
        HttpClient client = server.applicationContext.createBean(HttpClient, server.URL)

        expect: 'the second request is served from the document cache and is judged again'
        (1..2).every {
            String body = post(client, '{ allBooks { id } }')
            body.contains('the shelf is closed') && !body.contains('"data"')
        }
        // a field selected through a fragment is found too
        post(client, '{ ...shelf } fragment shelf on Query { allBooks { id } }').contains('the shelf is closed')
        post(client, '{ ... on Query { allBooks { id } } }').contains('the shelf is closed')
        post(client, '{ recentBooks { id } }').contains('"recentBooks"')

        cleanup:
        client?.close()
        server?.close()
    }

    private static String post(HttpClient client, String query) {
        client.toBlocking().retrieve(
                HttpRequest.POST('/graphql', [query: query]).contentType(MediaType.APPLICATION_JSON), String)
    }

}
