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
package example.websocket;

import io.micronaut.context.ApplicationContext;
import io.micronaut.graphql.tools.tck.Tck;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The server answers the handshake of a client that asks for the legacy {@code graphql-ws} sub-protocol with that same protocol. */
class ApolloHandshakeTest {

    @Test
    @Timeout(60)
    void theHandshakeAnswersTheGraphqlWsSubprotocol() throws Exception {
        Map<String, Object> properties = new LinkedHashMap<>(Tck.applicationProperties("data-loader"));
        properties.put("graphql.graphql-apollo-ws.enabled", true);
        try (ApplicationContext context = ApplicationContext.builder().properties(properties).start()) {
            EmbeddedServer server = context.getBean(EmbeddedServer.class).start();
            WebSocket socket = HttpClient.newHttpClient().newWebSocketBuilder().subprotocols("graphql-ws")
                    .buildAsync(URI.create("ws://" + server.getHost() + ":" + server.getPort() + "/graphql-ws"),
                            new WebSocket.Listener() { })
                    .get(10, TimeUnit.SECONDS);
            assertEquals("graphql-ws", socket.getSubprotocol());
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(10, TimeUnit.SECONDS);
        }
    }

}
