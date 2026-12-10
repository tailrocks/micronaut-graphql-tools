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
package io.micronaut.graphql.tools.execution

import graphql.schema.GraphQLSchema
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import io.micronaut.context.exceptions.ConfigurationException
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.internal.execution.timeout.FieldTimeoutInstrumentation
import io.micronaut.graphql.tools.internal.execution.timeout.TimeoutScheduler
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * How the keys of {@code execution.field-timeouts} are matched to the coordinates of the schema. A YAML source delivers a key
 * as written; a properties source delivers it with each capital letter turned into a hyphen and a lower-case letter and each
 * underscore into a hyphen, so the key is matched to the schema ignoring case, hyphens and underscores, and only when that
 * match is unique.
 */
class FieldTimeoutCoordinatesSpec extends Specification {

    static final String SCHEMA = '''
type Query {
  getURL: String
  userID: String
  books: String
  slowNonNull: String
}
type HTTPThing { x: String }
type My_Type { my_field: String }
type URLInfo { HTTPCode: String }
type Book { title: String }
'''

    static final String CLASH = '''
type Query {
  getURL: String
  getUrl: String
}
'''

    static final long TWO_SECONDS = TimeUnit.SECONDS.toNanos(2)

    private static GraphQLSchema schema(String sdl) {
        new SchemaGenerator().makeExecutableSchema(new SchemaParser().parse(sdl), graphql.schema.idl.RuntimeWiring.MOCKED_WIRING)
    }

    private static FieldTimeoutInstrumentation create(String sdl, Map<String, String> entries) {
        def configuration = new GraphQLToolsConfiguration.ExecutionConfiguration()
        configuration.setFieldTimeouts(entries.collectEntries { key, value -> [(key): Duration.ofSeconds(2)] })
        FieldTimeoutInstrumentation.create(schema(sdl), configuration, new TimeoutScheduler())
    }

    void "a key as a properties source delivers it applies to the field of that spelling: #key"() {
        given:
        def instrumentation = create(SCHEMA, [(key): '2s'])

        expect:
        instrumentation.nanosOf(type, field) == TWO_SECONDS

        where:
        key                       | type        | field
        '-query.get-url'          | 'Query'     | 'getURL'
        '-query.user-id'          | 'Query'     | 'userID'
        '-httpthing.x'            | 'HTTPThing' | 'x'
        '-my-type.my-field'       | 'My_Type'   | 'my_field'
        '-urlinfo.httpcode'       | 'URLInfo'   | 'HTTPCode'
        '-query.books'            | 'Query'     | 'books'
        '-book.title'             | 'Book'      | 'title'
        '-query.slow-non-null'    | 'Query'     | 'slowNonNull'
    }

    void "a key as a YAML source delivers it, as written, applies to that field: #key"() {
        given:
        def instrumentation = create(SCHEMA, [(key): '2s'])

        expect:
        instrumentation.nanosOf(type, field) == TWO_SECONDS

        where:
        key                  | type        | field
        'Query.getURL'       | 'Query'     | 'getURL'
        'Query.userID'       | 'Query'     | 'userID'
        'HTTPThing.x'        | 'HTTPThing' | 'x'
        'My_Type.my_field'   | 'My_Type'   | 'my_field'
        'URLInfo.HTTPCode'   | 'URLInfo'   | 'HTTPCode'
    }

    void "a key that is written exactly never applies to a field of a similar spelling"() {
        given:
        def instrumentation = create(CLASH, ['Query.getURL': '2s'])

        expect:
        instrumentation.nanosOf('Query', 'getURL') == TWO_SECONDS
        instrumentation.nanosOf('Query', 'getUrl') == 0
    }

    void "a key that two fields of the schema match after the normalization fails the startup and names both"() {
        when:
        create(CLASH, ['-query.get-url': '2s'])

        then:
        def e = thrown(ConfigurationException)
        e.message.contains('Query.getURL')
        e.message.contains('Query.getUrl')
    }

    void "two keys for one field fail the startup"() {
        when:
        create(SCHEMA, ['Query.getURL': '2s', '-query.get-url': '2s'])

        then:
        def e = thrown(ConfigurationException)
        e.message.contains('Query.getURL')
    }
}
