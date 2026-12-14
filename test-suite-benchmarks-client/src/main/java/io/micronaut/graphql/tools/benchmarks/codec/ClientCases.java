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
package io.micronaut.graphql.tools.benchmarks.codec;

import io.micronaut.context.ApplicationContext;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.serde.annotation.Serdeable;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The operations of the codec of the GraphQL client (#684): a request encoded, a response decoded with data, with its single root field
 * unwrapped and with errors. They run on a context of their own, so that no other case of the benchmarks has the client, Micronaut
 * Serialization or the HTTP stack on its classpath.
 */
public final class ClientCases implements AutoCloseable {

    /** The body of a request: a document, an operation name and variables, encoded by the client codec. */
    public static final String CLIENT_ENCODE_REQUEST = "clientEncodeRequest";
    /** A response with data, decoded to a record. */
    public static final String CLIENT_DECODE_DATA = "clientDecodeData";
    /** A response whose single root field is unwrapped while it is decoded. */
    public static final String CLIENT_DECODE_UNWRAP = "clientDecodeUnwrap";
    /** A response of errors with locations, a path and extensions. */
    public static final String CLIENT_DECODE_ERRORS = "clientDecodeErrors";

    /** The record that the codec cases decode to. */
    @Serdeable
    public record ClientBook(String id, String title, int pages, List<String> tags) {
    }

    /** One benchmarked operation. */
    @FunctionalInterface
    public interface Op {
        Object run() throws Exception;
    }

    private final ApplicationContext context;
    private final Map<String, Op> ops = new LinkedHashMap<>();

    public ClientCases() {
        context = ApplicationContext.run(Map.of(
                "micronaut.application.name", "client-cases",
                // the allocation gates run these cases on a classpath that also holds the server side, which would bind a schema that
                // these cases do not have: off, as in the loopback cases
                "graphql.enabled", false,
                "micronaut.graphql.tools.eager-init", false,
                "micronaut.graphql.tools.scalars.enabled", false));
        GraphQLCodec codec = context.getBean(GraphQLCodec.class);
        GraphQLRequest<ClientBook> clientRequest = GraphQLRequest.builder(ClientBook.class)
                .document("query Book($id: ID!) { book(id: $id) { id title pages tags } }")
                .operationName("Book")
                .variable("id", "b-1")
                .variable("limit", 10)
                .build();
        Argument<ClientBook> bookType = Argument.of(ClientBook.class);
        byte[] bookData = ("{\"data\":{\"id\":\"b-1\",\"title\":\"Dune\",\"pages\":412,\"tags\":[\"scifi\",\"classic\"]}}")
                .getBytes(StandardCharsets.UTF_8);
        byte[] bookUnwrap = ("{\"data\":{\"book\":{\"id\":\"b-1\",\"title\":\"Dune\",\"pages\":412,\"tags\":[\"scifi\",\"classic\"]}}}")
                .getBytes(StandardCharsets.UTF_8);
        byte[] errors = ("{\"errors\":[{\"message\":\"Not found\",\"locations\":[{\"line\":1,\"column\":9}],"
                + "\"path\":[\"book\"],\"extensions\":{\"code\":\"NOT_FOUND\"}}],\"data\":null}").getBytes(StandardCharsets.UTF_8);
        ops.put(CLIENT_ENCODE_REQUEST, () -> codec.encode(clientRequest));
        ops.put(CLIENT_DECODE_DATA, () -> codec.decode(bookData, bookType));
        ops.put(CLIENT_DECODE_UNWRAP, () -> codec.decodeUnwrapped(bookUnwrap, bookType));
        ops.put(CLIENT_DECODE_ERRORS, () -> codec.decode(errors, bookType));
    }

    public Op op(String name) {
        Op op = ops.get(name);
        if (op == null) {
            throw new IllegalArgumentException("No benchmarked operation " + name + ", known: " + ops.keySet());
        }
        return op;
    }

    /**
     * Whether the case names one of the codec operations.
     *
     * @param name the name of a case
     * @return whether it is a codec case
     */
    public static boolean isCodec(String name) {
        return CLIENT_ENCODE_REQUEST.equals(name) || CLIENT_DECODE_DATA.equals(name) || CLIENT_DECODE_UNWRAP.equals(name)
                || CLIENT_DECODE_ERRORS.equals(name);
    }

    @Override
    public void close() {
        context.close();
    }
}
