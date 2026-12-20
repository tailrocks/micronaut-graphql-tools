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
package io.micronaut.graphql.tools.client.testing;

import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Writes a reply to an exchange. The caller closes the exchange, which is also how a {@link Reply.Disconnect} drops the connection. */
final class ReplyWriter {

    private ReplyWriter() {
    }

    // writes a reply that is not delayed: a delay is waited out before
    static void write(HttpExchange exchange, Reply reply) throws IOException {
        switch (reply) {
            case Reply.Response response -> send(exchange, response, false);
            case Reply.Truncated truncated -> send(exchange, truncated.response(), true);
            case Reply.Disconnect disconnect -> {
                // nothing is written: closing the exchange before the headers drops the connection
            }
            case Reply.Delayed delayed -> throw new IllegalStateException("a delayed reply is waited out before it is written");
        }
    }

    private static void send(HttpExchange exchange, Reply.Response response, boolean truncate) throws IOException {
        response.headers().forEach((name, values) -> values.forEach(value -> exchange.getResponseHeaders().add(name, value)));
        // a reply to HEAD has no body: the JDK warns in its log when it is given a length for one
        boolean head = "HEAD".equals(exchange.getRequestMethod());
        byte[] body = head ? new byte[0] : response.body().getBytes(StandardCharsets.UTF_8);
        int status = response.status();
        if (truncate && !head) {
            exchange.sendResponseHeaders(status, body.length);
            OutputStream out = exchange.getResponseBody();
            out.write(body, 0, body.length / 2);
            out.flush();
        } else if (body.length == 0) {
            // a length of -1 is "no body", which is also all that a 204 or 304 may have; a length of 0 would make the JDK server answer
            // chunked
            exchange.sendResponseHeaders(status, -1);
        } else {
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
        }
    }
}
