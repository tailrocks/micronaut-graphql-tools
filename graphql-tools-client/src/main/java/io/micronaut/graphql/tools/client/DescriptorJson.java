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

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.beans.exceptions.IntrospectionException;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.graphql.tools.client.internal.serde.UnwrappedResponse;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.serde.config.annotation.SerdeConfig;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The JSON of an {@link OperationDescriptor}: its request body and the decoding of a response, with any Micronaut Serialization
 * mapper and no bean of the client. A response is read as a tree, because a mapper that the application builds does not know the
 * deserializers of the client.
 */
@Internal
final class DescriptorJson {

    private static final Argument<Map<String, Object>> MAP = Argument.mapOf(String.class, Object.class);
    private static final Argument<JsonNode> TREE = Argument.of(JsonNode.class);

    private DescriptorJson() {
    }

    /**
     * Writes the body of the request that sends an operation.
     *
     * @param mapper    the mapper
     * @param operation the operation
     * @return the JSON body
     */
    static byte[] encodeRequest(JsonMapper mapper, OperationDescriptor<?, ?> operation) {
        Map<String, @Nullable Object> body = new LinkedHashMap<>(4);
        body.put("query", operation.getDocument());
        body.put("operationName", operation.getName());
        body.put("variables", operation.getVariables());
        try {
            return mapper.writeValueAsBytes(MAP, body);
        } catch (IOException e) {
            throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "The request cannot be encoded: " + e.getMessage(), e);
        }
    }

    /**
     * Reads the {@code data} value of a response as the result of an operation.
     *
     * @param mapper    the mapper
     * @param operation the operation
     * @param data      the JSON of the value
     * @param <R>       the type of the result
     * @return the result, or {@code null} for a JSON null
     */
    static <R extends @Nullable Object> @Nullable R decodeData(JsonMapper mapper, OperationDescriptor<?, R> operation, byte[] data) {
        try {
            return readData(mapper, operation, mapper.readValue(data, TREE));
        } catch (IOException e) {
            throw failure(e);
        }
    }

    /**
     * Reads a response body, or the payload of a subscription.
     *
     * @param mapper    the mapper
     * @param operation the operation
     * @param body      the JSON of the response
     * @param <R>       the type of the result
     * @return the response, without an HTTP response
     */
    static <R extends @Nullable Object> GraphQLResponse<R> decodeResponse(JsonMapper mapper, OperationDescriptor<?, R> operation, byte[] body) {
        try {
            JsonNode root = mapper.readValue(body, TREE);
            if (root == null || !root.isObject()) {
                throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "The response cannot be decoded: it is not a JSON object");
            }
            R data = null;
            boolean hasData = false;
            List<GraphQLError> errors = List.of();
            Map<String, Object> extensions = Map.of();
            for (Map.Entry<String, JsonNode> entry : root.entries()) {
                switch (entry.getKey()) {
                    case "data" -> {
                        hasData = true;
                        data = readData(mapper, operation, entry.getValue());
                    }
                    case "errors" -> {
                        errors = readErrors(mapper, entry.getValue());
                    }
                    case "extensions" -> {
                        extensions = readMap(mapper, entry.getValue());
                    }
                    default -> {
                    }
                }
            }
            return new GraphQLResponse<>(data, hasData, errors, extensions, null);
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static <R extends @Nullable Object> @Nullable R readData(JsonMapper mapper, OperationDescriptor<?, R> operation,
                                                                     @Nullable JsonNode data) throws IOException {
        if (data == null || data.isNull()) {
            return null;
        }
        JsonNode value = data;
        if (operation.getRootField() != null) {
            if (data.isObject() && data.size() == 0) {
                return null;
            }
            if (!data.isObject() || data.size() != 1) {
                throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR,
                        "The response cannot be decoded: the data must be an object with the one root field " + operation.getRootField());
            }
            Iterator<Map.Entry<String, JsonNode>> fields = data.entries().iterator();
            value = fields.next().getValue();
            if (value.isNull()) {
                return null;
            }
        }
        Argument<R> type = operation.getResultType();
        if (type.getAnnotationMetadata().hasAnnotation(SerdeConfig.class)) {
            JsonNode wrapped = JsonNode.createObjectNode(Map.of("data", JsonNode.createObjectNode(Map.of("value", value))));
            try {
                return ((UnwrappedResponse<R>) mapper.readValueFromTree(wrapped, Argument.of(UnwrappedResponse.class, type))).response().data();
            } catch (IntrospectionException e) {
                throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR,
                        "The response cannot be decoded: a result read by a scalar codec needs a mapper that includes the package "
                                + "io.micronaut.graphql.tools.client, for example ObjectMapper.create(Map.of(), \"io.micronaut.graphql.tools.client\")", e);
            }
        }
        return mapper.readValueFromTree(value, type);
    }

    private static List<GraphQLError> readErrors(JsonMapper mapper, JsonNode errors) throws IOException {
        if (errors.isNull() || !errors.isArray()) {
            return List.of();
        }
        List<GraphQLError> result = new ArrayList<>(errors.size());
        for (JsonNode error : errors.values()) {
            JsonNode message = error.get("message");
            result.add(new GraphQLError(message != null && message.isString() ? message.getStringValue() : null,
                    readLocations(error.get("locations")), readPath(error.get("path")), readMap(mapper, error.get("extensions"))));
        }
        return result;
    }

    private static List<GraphQLError.Location> readLocations(@Nullable JsonNode locations) {
        if (locations == null || !locations.isArray()) {
            return List.of();
        }
        List<GraphQLError.Location> result = new ArrayList<>(locations.size());
        for (JsonNode location : locations.values()) {
            result.add(new GraphQLError.Location(integer(location.get("line")), integer(location.get("column"))));
        }
        return result;
    }

    private static int integer(@Nullable JsonNode node) {
        return node != null && node.isNumber() ? node.getIntValue() : 0;
    }

    private static List<Object> readPath(@Nullable JsonNode path) {
        if (path == null || !path.isArray()) {
            return List.of();
        }
        List<Object> result = new ArrayList<>(path.size());
        for (JsonNode segment : path.values()) {
            result.add(segment.isNumber() ? (Object) segment.getIntValue() : segment.coerceStringValue());
        }
        return result;
    }

    private static Map<String, Object> readMap(JsonMapper mapper, @Nullable JsonNode node) throws IOException {
        if (node == null || node.isNull()) {
            return Map.of();
        }
        if (!node.isObject()) {
            throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "The response cannot be decoded: expected an object");
        }
        return mapper.readValueFromTree(node, MAP);
    }

    private static GraphQLClientException failure(IOException e) {
        return new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "The response cannot be decoded: " + e.getMessage(), e);
    }
}
