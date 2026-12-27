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
package io.micronaut.graphql.tools.client;

import io.micronaut.core.type.Argument;
import io.micronaut.json.JsonMapper;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;

/**
 * Describes one GraphQL operation: its name, kind, document, the hash of the document, its variables as a typed object and the
 * type of its result. The request classes that the code generator writes in client mode implement it, and so can a class that
 * you write.
 *
 * <p>A descriptor sends nothing. {@link GraphQLHttpClient#executeBlocking(OperationDescriptor)} and its variants send it over
 * HTTP, and a transport of your own can send {@link #getDocument()} and {@link #getVariables()} itself and read the reply with the
 * decoders of this interface, which need no client: each takes a Micronaut Serialization {@link JsonMapper}, for example the
 * {@code ObjectMapper} bean of the application. A subscription is described by the same interface; the client does not send it,
 * and {@link #decodePayload(JsonMapper, byte[])} reads each payload that a streaming transport delivers.</p>
 *
 * <p>The result is the value of the root field when the operation selects exactly one ({@link #getRootField()} is not
 * {@code null}), and the {@code data} object otherwise.</p>
 *
 * @param <V> the type of the variables, a type that Micronaut Serialization can write
 * @param <R> the type of the result
 * @since 1.0.0
 */
public interface OperationDescriptor<V extends @Nullable Object, R extends @Nullable Object> {

    /**
     * Returns the name of the operation.
     *
     * @return the name, the {@code operationName} of the request
     */
    String getName();

    /**
     * Returns the kind of the operation.
     *
     * @return the kind
     */
    OperationType getKind();

    /**
     * Returns the document to send: the operation and the fragments it uses.
     *
     * @return the document, never blank
     */
    String getDocument();

    /**
     * Returns the hash of the document.
     *
     * @return the SHA-256 of the UTF-8 bytes of the document, as 64 hexadecimal digits
     */
    String getHash();

    /**
     * Returns the variables of this operation.
     *
     * @return the variables; an object with no component when the operation has no variable
     */
    V getVariables();

    /**
     * Returns the type of the result.
     *
     * @return the type that the value of the root field, or the {@code data} object, is read as
     */
    Argument<R> getResultType();

    /**
     * Returns the response key of the one root field that the operation selects.
     *
     * @return the response key, or {@code null} when the operation selects more than one root field and the result is the
     * {@code data} object
     */
    @Nullable String getRootField();

    /**
     * Reads the {@code data} of a response, the JSON object that the transport received, as the result.
     *
     * @param mapper the Micronaut Serialization mapper
     * @param data   the JSON text of the {@code data} value
     * @return the result, or {@code null} when the JSON is {@code null}
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLClientException with the code {@code decode-error} when the JSON cannot be read
     */
    default @Nullable R decodeData(JsonMapper mapper, byte[] data) {
        return DescriptorJson.decodeData(mapper, this, data);
    }

    /**
     * Reads the {@code data} of a response as the result.
     *
     * @param mapper the Micronaut Serialization mapper
     * @param data   the JSON text of the {@code data} value
     * @return the result, or {@code null} when the JSON is {@code null}
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLClientException with the code {@code decode-error} when the JSON cannot be read
     */
    default @Nullable R decodeData(JsonMapper mapper, String data) {
        return decodeData(mapper, data.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Reads a response body: the JSON object with {@code data}, {@code errors} and {@code extensions}. The result is the
     * envelope with the decoded data, and it carries no HTTP response.
     *
     * @param mapper the Micronaut Serialization mapper
     * @param body   the JSON text of the response
     * @return the response
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLClientException with the code {@code decode-error} when the JSON cannot be read
     */
    default GraphQLResponse<R> decodeResponse(JsonMapper mapper, byte[] body) {
        return DescriptorJson.decodeResponse(mapper, this, body);
    }

    /**
     * Reads a response body.
     *
     * @param mapper the Micronaut Serialization mapper
     * @param body   the JSON text of the response
     * @return the response
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLClientException with the code {@code decode-error} when the JSON cannot be read
     */
    default GraphQLResponse<R> decodeResponse(JsonMapper mapper, String body) {
        return decodeResponse(mapper, body.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Reads one payload of a subscription that a streaming transport delivered, for example the {@code payload} of a {@code next}
     * message. A payload has the shape of a response, so each one is decoded as {@link #decodeResponse(JsonMapper, byte[])} does.
     *
     * @param mapper  the Micronaut Serialization mapper
     * @param payload the JSON text of the payload
     * @return the response that the payload holds
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLClientException with the code {@code decode-error} when the JSON cannot be read
     */
    default GraphQLResponse<R> decodePayload(JsonMapper mapper, byte[] payload) {
        return decodeResponse(mapper, payload);
    }

    /**
     * Reads one payload of a subscription that a streaming transport delivered.
     *
     * @param mapper  the Micronaut Serialization mapper
     * @param payload the JSON text of the payload
     * @return the response that the payload holds
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLClientException with the code {@code decode-error} when the JSON cannot be read
     */
    default GraphQLResponse<R> decodePayload(JsonMapper mapper, String payload) {
        return decodeResponse(mapper, payload);
    }

    /**
     * Writes the JSON body of the HTTP request that sends this operation: {@code query}, {@code operationName} and
     * {@code variables}. A transport of your own can post it as it is.
     *
     * @param mapper the Micronaut Serialization mapper
     * @return the body
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLClientException with the code {@code decode-error} when the variables cannot be written
     */
    default byte[] encodeRequest(JsonMapper mapper) {
        return DescriptorJson.encodeRequest(mapper, this);
    }
}
