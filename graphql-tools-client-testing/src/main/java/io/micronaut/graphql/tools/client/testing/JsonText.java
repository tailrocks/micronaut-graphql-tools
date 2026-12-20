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
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.ServiceConfigurationError;

/** The JSON that the kit writes and reads: escaping of a string, the default mapper, a strict parse and the text of a tree. */
final class JsonText {

    // why a text that starts with a byte order mark is not JSON (RFC 8259: a parser may ignore one, a generator must not write one)
    static final String BYTE_ORDER_MARK_MESSAGE = "a byte order mark is not allowed in JSON text";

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

    // Tells whether the bytes start with the UTF-8 byte order mark. The mapper reads a text with one as it reads a text without, and the
    // check for text after the value does not see it, so the kit refuses it before the mapper: wire text has none, and a fixture has its
    // one mark removed where the file is read.
    static boolean startsWithByteOrderMark(byte[] json) {
        return json.length >= 3 && json[0] == (byte) 0xEF && json[1] == (byte) 0xBB && json[2] == (byte) 0xBF;
    }

    // reads a JSON tree, or returns null when the bytes are not valid JSON, start with a byte order mark or hold anything but whitespace
    // after the first value
    static @Nullable JsonNode parseOrNull(JsonMapper mapper, byte[] json) {
        return parse(mapper, json) instanceof Parse.Tree tree ? tree.node() : null;
    }

    // reads exactly one JSON value, and tells which of the ways of not being one the text has when it is not
    static Parse parse(JsonMapper mapper, byte[] json) {
        if (startsWithByteOrderMark(json)) {
            return new Parse.ByteOrderMark();
        }
        JsonNode tree;
        try {
            tree = mapper.readValue(json, JsonNode.class);
        } catch (IOException | RuntimeException e) {
            return new Parse.Malformed(shortCause(e));
        }
        // the mapper API has no check for trailing tokens and reads only the first value, so a doubled or padded text would pass
        if (hasTextAfterValue(json)) {
            return new Parse.TextAfterValue();
        }
        return new Parse.Tree(tree != null ? tree : JsonNode.nullNode());
    }

    // the first line of the message of a failure, without the position and source that a mapper appends to it
    private static String shortCause(Exception failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            return failure.getClass().getSimpleName();
        }
        String line = message.lines().findFirst().orElse("");
        int source = line.indexOf(" at [Source");
        return (source < 0 ? line : line.substring(0, source)).strip();
    }

    // reads the JSON text that a test wrote: the tree, or an IllegalArgumentException that starts with what the text is and says why it is
    // not JSON
    static JsonNode parseOrThrow(JsonMapper mapper, String text, String subject) {
        return switch (parse(mapper, text.getBytes(StandardCharsets.UTF_8))) {
            case Parse.Tree tree -> tree.node();
            case Parse.ByteOrderMark ignored ->
                    throw new IllegalArgumentException(subject + " is not valid JSON: " + BYTE_ORDER_MARK_MESSAGE);
            case Parse.Malformed ignored -> throw new IllegalArgumentException(subject + " is not valid JSON: " + text);
            case Parse.TextAfterValue ignored -> throw new IllegalArgumentException(subject + " is not valid JSON: " + text);
        };
    }

    // Tells whether anything but whitespace follows the first value of a text that the mapper has read as a value. It only finds where that
    // value ends, so it does not validate: a container ends at its matching bracket, a string at its closing quote, and a number or a
    // literal at the first whitespace or structural character. The bytes of a multi-byte UTF-8 character are all above 0x7f, so they never
    // match a structural character.
    private static boolean hasTextAfterValue(byte[] json) {
        int start = skipWhitespace(json, 0);
        if (start == json.length) {
            return false;
        }
        int end = switch (json[start]) {
            case '{', '[' -> endOfContainer(json, start);
            case '"' -> endOfString(json, start);
            default -> endOfLiteral(json, start);
        };
        return skipWhitespace(json, end) < json.length;
    }

    private static int skipWhitespace(byte[] json, int from) {
        int i = from;
        while (i < json.length && (json[i] == ' ' || json[i] == '\t' || json[i] == '\n' || json[i] == '\r')) {
            i++;
        }
        return i;
    }

    // the index after the bracket that closes the container that starts at the index
    private static int endOfContainer(byte[] json, int start) {
        int depth = 0;
        for (int i = start; i < json.length; i++) {
            switch (json[i]) {
                case '"' -> i = endOfString(json, i) - 1;
                case '{', '[' -> depth++;
                case '}', ']' -> {
                    if (--depth == 0) {
                        return i + 1;
                    }
                }
                default -> {
                }
            }
        }
        return json.length;
    }

    // the index after the quote that closes the string that starts at the index
    private static int endOfString(byte[] json, int start) {
        for (int i = start + 1; i < json.length; i++) {
            if (json[i] == '\\') {
                i++;
            } else if (json[i] == '"') {
                return i + 1;
            }
        }
        return json.length;
    }

    private static int endOfLiteral(byte[] json, int start) {
        int i = start;
        while (i < json.length && " \t\n\r,:{}[]\"".indexOf(json[i]) < 0) {
            i++;
        }
        return i;
    }

    // writes a tree as compact JSON text, members in their order: a JsonNode has no text form of its own
    static String render(JsonNode node) {
        StringBuilder out = new StringBuilder();
        render(node, out);
        return out.toString();
    }

    private static void render(JsonNode node, StringBuilder out) {
        if (node.isNull()) {
            out.append("null");
        } else if (node.isBoolean()) {
            out.append(node.getBooleanValue());
        } else if (node.isNumber()) {
            Number number = node.getNumberValue();
            out.append(number instanceof BigDecimal decimal ? decimal.toPlainString() : number.toString());
        } else if (node.isString()) {
            out.append(quote(node.getStringValue()));
        } else if (node.isArray()) {
            out.append('[');
            String separator = "";
            for (JsonNode element : node.values()) {
                out.append(separator);
                render(element, out);
                separator = ",";
            }
            out.append(']');
        } else {
            out.append('{');
            String separator = "";
            for (Map.Entry<String, JsonNode> member : node.entries()) {
                out.append(separator).append(quote(member.getKey())).append(':');
                render(member.getValue(), out);
                separator = ",";
            }
            out.append('}');
        }
    }

    // what reading a text as exactly one JSON value gave: the tree, or the reason that the text is not one
    sealed interface Parse {

        // the one value of the text; the JSON text null is a null node, and not a missing tree
        record Tree(JsonNode node) implements Parse {
        }

        // the mapper refused the text; the cause is the first line of what it said
        record Malformed(String cause) implements Parse {
        }

        // anything but whitespace follows the first value
        record TextAfterValue() implements Parse {
        }

        // the text starts with a byte order mark
        record ByteOrderMark() implements Parse {
        }
    }
}
