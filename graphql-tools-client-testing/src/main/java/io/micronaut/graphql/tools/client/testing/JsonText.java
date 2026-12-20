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

import io.micronaut.core.annotation.Nullable;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;

import java.io.IOException;
import java.util.ServiceConfigurationError;

/** The JSON that the kit writes and reads: escaping of a string, the default mapper and a tolerant parse. */
final class JsonText {

    private static volatile @Nullable JsonMapper defaultMapper;

    private JsonText() {
    }

    // returns the text as a JSON string literal, quotes included
    static String quote(String text) {
        StringBuilder out = new StringBuilder(text.length() + 2).append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    // Returns the mapper that Micronaut finds on the class path, the same for every server. On a class path with the Micronaut
    // Serialization API it is the default object mapper of that API, so no other lookup is needed. Two threads that race to create it
    // each make one, which is harmless: the mapper is only read.
    static JsonMapper defaultMapper() {
        JsonMapper mapper = defaultMapper;
        if (mapper == null) {
            try {
                mapper = JsonMapper.createDefault();
            } catch (RuntimeException | ServiceConfigurationError e) {
                throw new IllegalStateException("no JsonMapper is available: add a JSON implementation to the test class path, such as "
                        + "micronaut-serde-jackson, or give the builder a mapper with jsonMapper(...)", e);
            }
            defaultMapper = mapper;
        }
        return mapper;
    }

    // reads a JSON tree, or returns null when the bytes are not valid JSON
    static @Nullable JsonNode parseOrNull(JsonMapper mapper, byte[] json) {
        try {
            return mapper.readValue(json, JsonNode.class);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
