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
package example.hooks;

import io.micronaut.context.ApplicationContext;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MediaType;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.multipart.MultipartBody;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Runs on the JVM and as a native binary (nativeTest): the hooks for server code.
class ServerHooksTest {

    private EmbeddedServer server;

    @BeforeEach
    void start() {
        HooksFixtures.TRANSPORTS.clear();
        HooksFixtures.UPLOAD_ROUTES.clear();
        HooksFixtures.held = new CompletableFuture<>();
        HooksFixtures.heldStarted = new CountDownLatch(1);
        HooksFixtures.childCalled = new CountDownLatch(1);
        server = ApplicationContext.run(EmbeddedServer.class,
                Map.of("micronaut.graphql.tools.http.cancel-on-disconnect", false), HooksFixtures.SERVER_HOOKS);
    }

    @AfterEach
    void stop() {
        server.getApplicationContext().close();
    }

    @Test
    void theContextHooksAndTheUploadMarkReachServerCode() {
        try (HttpClient client = HttpClient.create(server.getURL())) {
            String plain = client.toBlocking().retrieve(HttpRequest.POST("/graphql", "{\"query\":\"{ hookUser }\"}"));
            MultipartBody upload = MultipartBody.builder()
                    .addPart("operations", "{\"query\":\"{ hookUser }\"}")
                    .addPart("map", "{}")
                    .build();
            String multipart = client.toBlocking().retrieve(
                    HttpRequest.POST("/graphql", upload).contentType(MediaType.MULTIPART_FORM_DATA_TYPE));

            assertTrue(plain.contains("\"hookUser\":\"user-1\""), plain);
            assertTrue(multipart.contains("\"hookUser\":\"user-1\""), multipart);
            assertEquals(List.of("HTTP", "HTTP"), HooksFixtures.TRANSPORTS);
            assertEquals(List.of(false, true), HooksFixtures.UPLOAD_ROUTES);
        }
    }

    @Test
    void aRequestWhoseClientLeftRunsToItsEndWhenCancellationIsOff() throws IOException, InterruptedException {
        byte[] body = "{\"query\":\"{ hookHeld { child } }\"}".getBytes(StandardCharsets.UTF_8);
        try (Socket socket = new Socket(server.getHost(), server.getPort())) {
            socket.getOutputStream().write(("POST /graphql HTTP/1.1\r\nHost: " + server.getHost()
                    + "\r\nContent-Type: application/json\r\nContent-Length: " + body.length + "\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().write(body);
            socket.getOutputStream().flush();
            assertTrue(HooksFixtures.heldStarted.await(10, TimeUnit.SECONDS));
        }
        // the server notices the closed connection before the field has its value
        TimeUnit.MILLISECONDS.sleep(500);
        HooksFixtures.held.complete(new HooksFixtures.HookNode());

        assertTrue(HooksFixtures.childCalled.await(10, TimeUnit.SECONDS));
    }
}
