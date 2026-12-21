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
import spock.lang.Specification

/**
 * A configured client is checked when the application starts, and the message names the key that is wrong.
 */
class NamedClientsValidationSpec extends Specification {

    private static final String PREFIX = 'micronaut.graphql.tools.client.clients.'

    void "an invalid client stops the startup, and the message names the key"() {
        when:
        ApplicationContext.run(config).close()

        then:
        def e = thrown(Exception)
        e.message.contains(message)

        where:
        config                                                                              || message
        [(PREFIX + 'shop-a.service-id'): 'shop-a', (PREFIX + 'shop-a.url'): 'http://h']     || PREFIX + 'shop-a: set exactly one of service-id and url, not both'
        [(PREFIX + 'shop-a.endpoint'): '/graphql']                                          || PREFIX + 'shop-a: set one of service-id and url'
        [(PREFIX + 'shop-a.service-id'): '  ']                                              || PREFIX + 'shop-a.service-id must not be blank'
        [(PREFIX + 'shop-a.url'): ' ']                                                      || PREFIX + 'shop-a.url must not be blank'
        [(PREFIX + 'shop-a.service-id'): 'https://h/graphql']                               || PREFIX + 'shop-a.service-id is a URL: use the url key'
        [(PREFIX + 'shop-a.url'): 'ftp://h']                                                || PREFIX + 'shop-a.url must be an absolute http or https URL with a host: ftp://h'
        [(PREFIX + 'shop-a.url'): 'localhost:8080']                                         || PREFIX + 'shop-a.url must be an absolute http or https URL with a host: localhost:8080'
        [(PREFIX + 'shop-a.url'): 'http:///graphql']                                        || PREFIX + 'shop-a.url must be an absolute http or https URL with a host: http:///graphql'
        [(PREFIX + 'shop-a.service-id'): 'shop-a', (PREFIX + 'shop-a.endpoint'): ' ']       || PREFIX + 'shop-a.endpoint must not be blank'
        [(PREFIX + 'shop-a.service-id'): 'shop-a', (PREFIX + 'shop-a.endpoint'): '']        || PREFIX + 'shop-a.endpoint must not be blank'
        [(PREFIX + '.service-id'): 'shop-a']                                                || PREFIX + '<name>: the name of a client must contain a letter or a digit, found ""'
        [(PREFIX + ' .service-id'): 'shop-a']                                               || PREFIX + '<name>: the name of a client must contain a letter or a digit'
    }

    void "the client that is wrong is named, among valid ones"() {
        when:
        ApplicationContext.run([
                (PREFIX + 'tenant-a.service-id'): 'tenant-a',
                (PREFIX + 'tenant-b.url')       : 'https://tenant-b.example.com',
                (PREFIX + 'tenant-b.endpoint')  : '/api/graphql',
                (PREFIX + 'tenant-c.service-id'): 'tenant-c',
                (PREFIX + 'tenant-c.url')       : 'https://tenant-c.example.com',
        ]).close()

        then:
        def e = thrown(Exception)
        e.message.contains(PREFIX + 'tenant-c: set exactly one of service-id and url, not both')
    }

    void "a configuration that is valid starts without a server and without creating a transport"() {
        given:
        def context = ApplicationContext.run([
                'registry.counting'             : 'true',
                (PREFIX + 'tenant-a.service-id'): 'tenant-a',
                (PREFIX + 'tenant-b.url')       : 'https://tenant-b.example.com',
        ])

        expect:
        context.getBean(CountingTransport).lookups().empty

        cleanup:
        context.close()
    }
}
