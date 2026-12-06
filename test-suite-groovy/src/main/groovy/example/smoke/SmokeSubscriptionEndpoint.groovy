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
package example.smoke

import groovy.transform.CompileStatic
import io.micronaut.json.JsonMapper
import io.micronaut.websocket.CloseReason
import io.micronaut.websocket.WebSocketSession
import io.micronaut.websocket.annotation.OnMessage
import io.micronaut.websocket.annotation.ServerWebSocket

import java.nio.charset.StandardCharsets

/**
 * A synthetic graphql-transport-ws endpoint for the client smoke test: the connection_init payload {@code {"token":"secret"}} is
 * acknowledged and any other closes with 4403; a subscription streams three results ({@code ticks} 1 to 3) and completes.
 */
@CompileStatic
@ServerWebSocket(value = '/smoke-subscriptions', subprotocols = 'graphql-transport-ws')
class SmokeSubscriptionEndpoint {

    private final JsonMapper mapper

    SmokeSubscriptionEndpoint(JsonMapper mapper) {
        this.mapper = mapper
    }

    @OnMessage
    void onMessage(String message, WebSocketSession session) {
        Map<String, Object> root = mapper.readValue(message.getBytes(StandardCharsets.UTF_8), Map)
        String type = String.valueOf(root.get('type'))
        // plain Java calls only: a Groovy default method (a GString, a `switch` on a string) cannot be loaded in a native image
        if ('connection_init'.equals(type)) {
            Map<String, Object> payload = (Map<String, Object>) root.get('payload')
            if (payload != null && 'secret'.equals(payload.get('token'))) {
                session.sendSync('{"type":"connection_ack"}')
            } else {
                session.close(new CloseReason(4403, 'Forbidden'))
            }
        } else if ('subscribe'.equals(type)) {
            String id = String.valueOf(root.get('id'))
            for (int i = 1; i <= 3; i++) {
                session.sendSync(String.format('{"id":"%s","type":"next","payload":{"data":{"ticks":%d}}}', id, i))
            }
            session.sendSync(String.format('{"id":"%s","type":"complete"}', id))
        }
    }
}
