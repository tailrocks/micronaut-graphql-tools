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
package io.micronaut.graphql.tools.client.internal.serde;

import io.micronaut.context.BeanProvider;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.GraphQLError;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.serde.ObjectMapper;
import jakarta.inject.Singleton;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Encodes requests and decodes responses with the application's Micronaut Serialization {@link ObjectMapper}. It fails when it is
 * created, which is when the first client is, if the application has no Micronaut Serialization JSON implementation.
 */
@Internal
@Singleton
public final class GraphQLCodec {

    private static final Argument<Map<String, Object>> MAP = Argument.mapOf(String.class, Object.class);
    private static final Argument<JsonNode> TREE = Argument.of(JsonNode.class);
    // the serializer of a request reads no type argument, so one argument serves every data type
    @SuppressWarnings("rawtypes")
    private static final Argument<GraphQLRequest> REQUEST = Argument.of(GraphQLRequest.class);
    private static final Argument<OperationRequest> OPERATION = Argument.of(OperationRequest.class);
    private static final Argument<OperationVariables> VARIABLES = Argument.of(OperationVariables.class);

    private final ObjectMapper mapper;
    // the response types per data type, so that decoding does not build them again: a schema has a fixed set of data types
    private final Map<Argument<?>, Argument<?>> plainResponseTypes = new ConcurrentHashMap<>();
    private final Map<Argument<?>, Argument<?>> unwrappedResponseTypes = new ConcurrentHashMap<>();
    // the mapper of each response type, by its data type, which holds the deserializer of that type: Serde builds a bean deserializer on every lookup of a
    // type without it (#1620), and the set of response types is as small as the set of data types
    private final Map<Argument<?>, JsonMapper> plainResponseMappers = new ConcurrentHashMap<>();
    private final Map<Argument<?>, JsonMapper> unwrappedResponseMappers = new ConcurrentHashMap<>();

    GraphQLCodec(BeanProvider<ObjectMapper> mappers) {
        if (!mappers.isPresent()) {
            throw new ConfigurationException("The GraphQL client needs Micronaut Serialization, and no JSON implementation of it is on the classpath. "
                    + "Add the module io.micronaut.serde:micronaut-serde-jackson, which provides the JSON mapper of the client.");
        }
        this.mapper = mappers.get();
    }

    private GraphQLCodec(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * Creates a codec for a programmatic client.
     *
     * @param mapper the mapper
     * @return the codec
     */
    @Internal
    public static GraphQLCodec create(ObjectMapper mapper) {
        return new GraphQLCodec(Objects.requireNonNull(mapper, "mapper"));
    }

    /**
     * Encodes a request as the JSON body of an HTTP request.
     *
     * @param request the request
     * @return the body
     */
    public byte[] encode(GraphQLRequest<?> request) {
        try {
            return mapper.writeValueAsBytes(REQUEST, request);
        } catch (IOException e) {
            throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "The request cannot be encoded: " + e.getMessage(), e);
        }
    }

    /**
     * Encodes an operation descriptor as the JSON body of an HTTP request.
     *
     * @param operation the operation
     * @return the body
     */
    public byte[] encode(OperationDescriptor<?, ?> operation) {
        return operation.encodeRequest(mapper);
    }

    /**
     * Encodes the call of a declarative client as the JSON body of an HTTP request.
     *
     * @param request the call
     * @return the body
     */
    public byte[] encode(OperationRequest request) {
        try {
            return mapper.writeValueAsBytes(OPERATION, request);
        } catch (IOException e) {
            throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "The request cannot be encoded: " + e.getMessage(), e);
        }
    }

    /**
     * Encodes the variables of a declarative call as the JSON text of a URL parameter, each with the serializer of its declared type.
     *
     * @param request the call
     * @return the JSON text
     */
    public String encodeVariables(OperationRequest request) {
        try {
            return mapper.writeValueAsString(VARIABLES, new OperationVariables(request));
        } catch (IOException e) {
            throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "The request cannot be encoded: " + e.getMessage(), e);
        }
    }

    /**
     * Encodes the variables or the extensions of a request as the JSON text of a URL parameter.
     *
     * @param value the map
     * @return the JSON text
     */
    public String encodeValue(Map<String, Object> value) {
        try {
            return mapper.writeValueAsString(MAP, OmittedEntries.remove(value));
        } catch (IOException e) {
            throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "The request cannot be encoded: " + e.getMessage(), e);
        }
    }

    /**
     * Returns the type that {@link #decode(byte[], Argument, boolean)} reads a response as. A caller that decodes many responses
     * of one type creates it once.
     *
     * @param dataType the type of the {@code data}, or of the root field when it is unwrapped
     * @param unwrap   whether the {@code data} is an object with one root field and the result is the value of that field
     * @return the type of the response
     */
    public Argument<?> responseType(Argument<?> dataType, boolean unwrap) {
        return unwrap ? unwrappedResponseTypes.computeIfAbsent(dataType, GraphQLCodec::unwrappedResponseType)
                : plainResponseTypes.computeIfAbsent(dataType, GraphQLCodec::plainResponseType);
    }

    /**
     * Returns the mapper that holds the deserializer of a response type. It is created once per data type and shared by every thread,
     * as Serde does for the mapper that {@code createSpecific} returns, and it is a mapper that finds the deserializer for each document
     * when Serde cannot prepare one for the type. It is found by the data type, which hashes without allocating for a class, unlike the
     * response type.
     */
    private JsonMapper responseMapper(Argument<?> responseType, boolean unwrap) {
        Map<Argument<?>, JsonMapper> mappers = unwrap ? unwrappedResponseMappers : plainResponseMappers;
        Argument<?> dataType = UnwrappedResponse.dataType(responseType);
        JsonMapper found = mappers.get(dataType);
        if (found != null) {
            return found;
        }
        // the lambda captures this codec, so it is built only for a type that has no mapper yet
        return mappers.computeIfAbsent(dataType, type -> mapper.createSpecific(responseType(type, unwrap)));
    }

    private static Argument<?> plainResponseType(Argument<?> dataType) {
        return Argument.of(GraphQLResponse.class, dataType);
    }

    private static Argument<?> unwrappedResponseType(Argument<?> dataType) {
        return Argument.of(UnwrappedResponse.class, dataType);
    }

    /**
     * Decodes a response.
     *
     * @param body     the JSON body
     * @param dataType the type of the {@code data}
     * @param <D>      the type of the {@code data}
     * @return the response
     */
    @SuppressWarnings("unchecked")
    public <D> GraphQLResponse<D> decode(byte[] body, Argument<D> dataType) {
        return (GraphQLResponse<D>) decode(body, responseType(dataType, false), false);
    }

    /**
     * Decodes a response whose {@code data} is an object with one root field, and returns the value of that field as the data.
     *
     * @param body     the JSON body
     * @param dataType the type of the root field
     * @param <D>      the type of the root field
     * @return the response
     */
    @SuppressWarnings("unchecked")
    public <D> GraphQLResponse<D> decodeUnwrapped(byte[] body, Argument<D> dataType) {
        return (GraphQLResponse<D>) decode(body, responseType(dataType, true), true);
    }

    /**
     * Decodes a response as a type that {@link #responseType(Argument, boolean)} made.
     *
     * @param body         the JSON body
     * @param responseType the type of the response
     * @param unwrap       the {@code unwrap} that made the type
     * @return the response
     */
    public GraphQLResponse<?> decode(byte[] body, Argument<?> responseType, boolean unwrap) {
        try {
            Object decoded = responseMapper(responseType, unwrap).readValue(body, responseType);
            return unwrap ? ((UnwrappedResponse<?>) decoded).response() : (GraphQLResponse<?>) decoded;
        } catch (IOException e) {
            throw decodeFailure(e);
        }
    }

    /**
     * Reads a JSON text as a tree.
     *
     * @param text the JSON text
     * @return the tree
     */
    public JsonNode readTree(String text) {
        try {
            return mapper.readValue(text, TREE);
        } catch (IOException e) {
            throw decodeFailure(e);
        }
    }

    /**
     * Writes a JSON tree as text.
     *
     * @param node the tree
     * @return the JSON text
     */
    public String writeTree(JsonNode node) {
        try {
            return mapper.writeValueAsString(TREE, node);
        } catch (IOException e) {
            throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "The message cannot be encoded: " + e.getMessage(), e);
        }
    }

    /**
     * Decodes a response that a streaming transport delivered as a tree, as a type that {@link #responseType(Argument, boolean)} made.
     *
     * @param payload      the JSON tree of the response
     * @param responseType the type of the response
     * @param unwrap       the {@code unwrap} that made the type
     * @return the response
     */
    public GraphQLResponse<?> decode(JsonNode payload, Argument<?> responseType, boolean unwrap) {
        try {
            Object decoded = responseMapper(responseType, unwrap).readValueFromTree(payload, responseType);
            return unwrap ? ((UnwrappedResponse<?>) decoded).response() : (GraphQLResponse<?>) decoded;
        } catch (IOException e) {
            throw decodeFailure(e);
        }
    }

    /**
     * Decodes a payload that a streaming transport delivered, for an operation that a descriptor describes.
     *
     * @param operation the operation
     * @param payload   the JSON tree of the payload
     * @param <R>       the type of the result
     * @return the response
     */
    public <R> GraphQLResponse<R> decodePayload(OperationDescriptor<?, R> operation, JsonNode payload) {
        return operation.decodePayload(mapper, writeTree(payload));
    }

    /**
     * Reads the payload of an {@code error} message of a streaming transport: a list of GraphQL errors.
     *
     * @param payload the JSON tree of the payload
     * @return the errors, empty when the payload holds none
     */
    public List<GraphQLError> decodeErrors(JsonNode payload) {
        JsonNode wrapper = JsonNode.createObjectNode(Map.of("errors", payload));
        return decode(wrapper, Argument.of(GraphQLResponse.class, Argument.OBJECT_ARGUMENT), false).errors();
    }

    /**
     * Encodes the payload of a {@code connection_init} message.
     *
     * @param payload a bean that Micronaut Serialization can write, or a map
     * @return the JSON text
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public String encodeConnectionPayload(Object payload) {
        try {
            return mapper.writeValueAsString(payload instanceof Map ? (Argument) MAP : (Argument) Argument.of(payload.getClass()), payload);
        } catch (IOException | RuntimeException e) {
            throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "The connection payload cannot be encoded: " + e, e);
        }
    }

    private static GraphQLClientException decodeFailure(IOException e) {
        return new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "The response cannot be decoded: " + e.getMessage(), e);
    }
}
