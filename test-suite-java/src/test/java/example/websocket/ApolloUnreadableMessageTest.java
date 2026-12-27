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

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import io.micronaut.context.ApplicationContext;
import io.micronaut.graphql.tools.tck.Tck;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A message of the legacy {@code graphql-ws} sub-protocol that the server cannot read is answered with {@code connection_error},
 * and the log says how long the message is, not what it says.
 */
class ApolloUnreadableMessageTest {

    private static final String TEXT = "the-text-of-a-client";

    /** A {@code connection_init} without its last brace. */
    private static final String UNREADABLE = "{\"type\":\"connection_init\",\"payload\":{\"name\":\"" + TEXT + "\"}";

    @Test
    @Timeout(60)
    void anUnreadableMessageIsLoggedByItsLengthAndNotByItsText() throws Exception {
        Map<String, Object> properties = new LinkedHashMap<>(Tck.applicationProperties("data-loader"));
        properties.put("graphql.graphql-apollo-ws.enabled", true);
        ListAppender<ILoggingEvent> log = new ListAppender<>();
        log.list = new CopyOnWriteArrayList<>();
        // the root logger, so that no logger of the application can write the text without this test seeing it
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        // the application closes first, which ends the connection, so that closing the client does not wait for it after a failure
        try (HttpClient client = HttpClient.newHttpClient();
                ApplicationContext context = ApplicationContext.builder().properties(properties).start()) {
            EmbeddedServer server = context.getBean(EmbeddedServer.class).start();
            Messages messages = new Messages();
            WebSocket socket = client.newWebSocketBuilder().subprotocols("graphql-ws")
                    .buildAsync(URI.create("ws://" + server.getHost() + ":" + server.getPort() + "/graphql-ws"), messages)
                    .get(10, TimeUnit.SECONDS);
            // after the start of the application, which configures the logging
            log.start();
            root.addAppender(log);

            socket.sendText(UNREADABLE, true).get(10, TimeUnit.SECONDS);
            assertEquals("{\"type\":\"connection_error\"}", messages.next());
            // the connection stays open and serves the next message; after its answer the server is done with the unreadable one
            socket.sendText("{\"type\":\"connection_init\"}", true).get(10, TimeUnit.SECONDS);
            assertEquals("{\"type\":\"connection_ack\"}", messages.next());

            List<String> lines = log.list.stream()
                    .map(event -> event.getFormattedMessage()
                            + (event.getThrowableProxy() == null ? "" : ThrowableProxyUtil.asString(event.getThrowableProxy())))
                    .toList();
            assertTrue(lines.stream().noneMatch(line -> line.contains(TEXT)), () -> "the log holds the text of the message: " + lines);
            assertTrue(lines.stream().anyMatch(line -> line.contains(UNREADABLE.length() + " characters")),
                    () -> "the log does not say the length of the message: " + lines);
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(10, TimeUnit.SECONDS);
        } finally {
            root.detachAppender(log);
        }
    }

    private static final class Messages implements WebSocket.Listener {

        private final BlockingQueue<String> queue = new LinkedBlockingQueue<>();
        private final StringBuilder partial = new StringBuilder();

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            partial.append(data);
            if (last) {
                // the server sends keep-alive messages between the ones that matter
                if (!partial.toString().contains("\"ka\"")) {
                    queue.add(partial.toString());
                }
                partial.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            queue.add("closed " + statusCode + " " + reason);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            queue.add("error " + error);
        }

        String next() throws InterruptedException {
            String message = queue.poll(10, TimeUnit.SECONDS);
            assertNotNull(message, "no message in 10 seconds");
            return message;
        }
    }

}
