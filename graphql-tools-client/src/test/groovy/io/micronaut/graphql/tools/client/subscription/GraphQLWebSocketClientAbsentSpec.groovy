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
package io.micronaut.graphql.tools.client.subscription

import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.client.GraphQLWebSocketClient
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import spock.lang.Specification

/**
 * Runs only in the testWithoutWebSocket task, whose class path has no Micronaut WebSocket module: an application that does not add
 * the module still starts, and a GraphQLWebSocketClient is not a bean.
 */
class GraphQLWebSocketClientAbsentSpec extends Specification {

    void "the task really has no WebSocket module on the class path"() {
        when:
        Class.forName('io.micronaut.websocket.WebSocketClientRegistry')

        then:
        thrown(ClassNotFoundException)
    }

    void "a GraphQLWebSocketClient is not a bean without the WebSocket module, and the rest of the client still starts"() {
        when:
        def context = ApplicationContext.run()

        then:
        !context.containsBean(GraphQLWebSocketClient)
        context.containsBean(GraphQLCodec)

        cleanup:
        context.close()
    }
}
