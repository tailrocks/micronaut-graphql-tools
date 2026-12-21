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
package io.micronaut.graphql.tools.client.testing

import io.micronaut.json.JsonMapper
import io.micronaut.json.tree.JsonNode
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Specification

/** Which mapper reads the request bodies: the default of the class path, or the one the builder is given. */
class DefaultJsonMapperSpec extends Specification {

    @AutoCleanup GraphQLStubServer server

    void "the server reads a body with the default mapper on the class path of the module"() {
        given:
        server = GraphQLStubServer.start('/graphql', Reply.data('{}'))

        when:
        Wire.post(server.endpoint, '{"operationName":"Read","variables":{"a":[1,2]}}')

        then:
        server.onlyRequest.operationName == 'Read'
        server.onlyRequest.variables.get('a').size() == 2
    }

    void "the default mapper of Micronaut is available on the class path of the module and reads a tree"() {
        expect:
        JsonMapper.createDefault().readValue('{"a":1}', JsonNode).get('a').intValue == 1
    }

    void "a mapper that the builder is given reads the bodies"() {
        given:
        def mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client.testing')
        server = GraphQLStubServer.builder().endpoint('/graphql').jsonMapper(mapper).build()
        server.replyWith(Reply.data('{}'))

        when:
        Wire.post(server.endpoint, '{"operationName":"Read"}')

        then:
        server.onlyRequest.operationName == 'Read'

        cleanup:
        mapper.close()
    }
}
