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

import io.micronaut.context.exceptions.ConfigurationException
import spock.lang.Specification

class ServiceEndpointsSpec extends Specification {

    void "the base path and the endpoint are joined with exactly one slash"() {
        expect:
        ServiceEndpoints.join(base, endpoint) == joined

        where:
        base         | endpoint        || joined
        ''           | '/graphql'      || '/graphql'
        ''           | 'graphql'       || '/graphql'
        '/shops/foo' | '/graphql'      || '/shops/foo/graphql'
        '/shops/foo' | 'graphql'       || '/shops/foo/graphql'
        '/shops/foo' | '//a/b.json'    || '/shops/foo/a/b.json'
    }

    void "the base path is the path of the URLs of the service, without a trailing slash"() {
        expect:
        ServiceEndpoints.basePath('shop', urls.collect { URI.create(it) }) == path

        where:
        urls                                                  || path
        ['http://host:8080']                                  || ''
        ['http://host:8080/']                                 || ''
        ['http://host:8080/shops/foo']                        || '/shops/foo'
        ['http://host:8080/shops/foo/']                       || '/shops/foo'
        ['http://a/shops/foo', 'http://b:81/shops/foo/']      || '/shops/foo'
    }

    void "URLs with different paths have no base path"() {
        when:
        ServiceEndpoints.basePath('shop', [URI.create('http://a/one'), URI.create('http://b/two')])

        then:
        def e = thrown(ConfigurationException)
        e.message.contains("'shop'")
    }
}
