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
package io.micronaut.graphql.tools.client.internal.multipart;

import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.client.Upload;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MediaType;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.http.client.multipart.MultipartBody;
import io.micronaut.json.tree.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the request of the GraphQL multipart request specification from the JSON body that holds the placeholders of an
 * {@link UploadScan}: the {@code operations} part, the {@code map} part and one part for each file, in that order.
 */
@Internal
public final class MultipartEncoder {

    private MultipartEncoder() {
    }

    /**
     * Makes the POST request of a body that holds files.
     *
     * @param endpoint the path of the request
     * @param codec    the codec that reads and writes the JSON
     * @param json     the JSON body, in which each file is a placeholder
     * @param scan     the scan that met the files
     * @return the request
     */
    public static MutableHttpRequest<?> request(String endpoint, GraphQLCodec codec, byte[] json, UploadScan scan) {
        String prefix = scan.prefix();
        Map<Integer, List<String>> paths = new LinkedHashMap<>();
        JsonNode operations = replace(codec.readTree(new String(json, StandardCharsets.UTF_8)), prefix, "", paths);
        MultipartBody.Builder body = MultipartBody.builder().addPart("operations", codec.writeTree(operations));
        body.addPart("map", codec.encodeValue(map(paths)));
        List<Upload> uploads = scan.uploads();
        for (int i = 0; i < uploads.size(); i++) {
            add(body, Integer.toString(i), uploads.get(i));
        }
        return HttpRequest.POST(endpoint, body.build()).contentType(MediaType.MULTIPART_FORM_DATA_TYPE);
    }

    private static void add(MultipartBody.Builder body, String part, Upload upload) {
        MediaType type = MediaType.of(upload.getContentType());
        if (upload.getBytes() != null) {
            body.addPart(part, upload.getFileName(), type, upload.getBytes());
        } else if (upload.getPath() != null) {
            Path path = upload.getPath();
            if (!Files.isRegularFile(path)) {
                throw new GraphQLClientException(GraphQLClientException.UPLOAD_ERROR, "The upload file does not exist or is not a file: " + path);
            }
            body.addPart(part, upload.getFileName(), type, path.toFile());
        } else {
            body.addPart(part, upload.getFileName(), type, readStream(upload));
        }
    }

    /**
     * Reads the stream of an upload to its end and closes it, whether the read succeeds or fails. The bytes are kept for the body, so
     * the transports never see the stream: the Netty encoder reads a stream part into memory too, and it never closes the stream.
     */
    private static byte[] readStream(Upload upload) {
        try (InputStream stream = upload.asStream()) {
            byte[] content = stream.readAllBytes();
            if (content.length != upload.getStreamLength()) {
                throw new GraphQLClientException(GraphQLClientException.UPLOAD_ERROR, "The stream of the upload '" + upload.getFileName()
                        + "' holds " + content.length + " bytes, not the " + upload.getStreamLength() + " that were declared");
            }
            return content;
        } catch (IOException e) {
            throw new GraphQLClientException(GraphQLClientException.UPLOAD_ERROR,
                    "The stream of the upload '" + upload.getFileName() + "' could not be read: " + e.getMessage(), e);
        }
    }

    private static Map<String, Object> map(Map<Integer, List<String>> paths) {
        Map<String, Object> map = new LinkedHashMap<>();
        paths.forEach((index, indexPaths) -> map.put(Integer.toString(index), List.copyOf(indexPaths)));
        return map;
    }

    private static JsonNode replace(JsonNode node, String prefix, String path, Map<Integer, List<String>> paths) {
        if (node.isString() && node.getStringValue().startsWith(prefix)) {
            int index = Integer.parseInt(node.getStringValue().substring(prefix.length()));
            paths.computeIfAbsent(index, key -> new ArrayList<>()).add(path);
            return JsonNode.nullNode();
        }
        if (node.isObject()) {
            Map<String, JsonNode> copy = new LinkedHashMap<>();
            for (Map.Entry<String, JsonNode> entry : node.entries()) {
                copy.put(entry.getKey(), replace(entry.getValue(), prefix, path.isEmpty() ? entry.getKey() : path + '.' + entry.getKey(), paths));
            }
            return JsonNode.createObjectNode(copy);
        }
        if (node.isArray()) {
            List<JsonNode> copy = new ArrayList<>();
            int index = 0;
            for (JsonNode element : node.values()) {
                copy.add(replace(element, prefix, path + '.' + index++, paths));
            }
            return JsonNode.createArrayNode(copy);
        }
        return node;
    }
}
