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
package io.micronaut.graphql.tools.client.subscription;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A TCP relay in front of a server that holds every byte the server sends back until the test releases it. The client sees a handshake
 * that does not complete until then, while the real Micronaut WebSocket client and the real server do the rest.
 */
final class HoldingProxy implements AutoCloseable {

    private final ServerSocket listener;
    private final int upstreamPort;
    private final CountDownLatch released = new CountDownLatch(1);
    private final CompletableFuture<Void> started = new CompletableFuture<>();
    private final CompletableFuture<Void> clientClosed = new CompletableFuture<>();
    private final ExecutorService threads = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task);
        thread.setDaemon(true);
        return thread;
    });

    HoldingProxy(int upstreamPort) throws IOException {
        this.upstreamPort = upstreamPort;
        this.listener = new ServerSocket(0);
        threads.execute(this::accept);
    }

    /**
     * Returns the port the client connects to.
     *
     * @return the port of the relay
     */
    int port() {
        return listener.getLocalPort();
    }

    /**
     * Completes when the client sends the first bytes of a connection, that is the handshake request.
     *
     * @return the future that completes on the first bytes from the client
     */
    CompletableFuture<Void> started() {
        return started;
    }

    /**
     * Completes when the client closes its connection to the relay.
     *
     * @return the future that completes when the client side of a connection ends
     */
    CompletableFuture<Void> clientClosed() {
        return clientClosed;
    }

    /** Lets the held bytes of the server through. */
    void release() {
        released.countDown();
    }

    private void accept() {
        while (!listener.isClosed()) {
            try {
                Socket client = listener.accept();
                Socket upstream = new Socket("localhost", upstreamPort);
                threads.execute(() -> copy(client, upstream, false));
                threads.execute(() -> copy(upstream, client, true));
            } catch (IOException e) {
                return;
            }
        }
    }

    private void copy(Socket from, Socket to, boolean fromServer) {
        try (InputStream in = from.getInputStream(); OutputStream out = to.getOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (fromServer) {
                    released.await();
                } else {
                    started.complete(null);
                }
                out.write(buffer, 0, read);
                out.flush();
            }
        } catch (IOException | InterruptedException e) {
            // one side is gone: the other side ends with it
        } finally {
            if (!fromServer) {
                clientClosed.complete(null);
            }
            closeQuietly(from);
            closeQuietly(to);
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException e) {
            // already closed
        }
    }

    @Override
    public void close() throws IOException {
        released.countDown();
        listener.close();
        threads.shutdownNow();
    }
}
