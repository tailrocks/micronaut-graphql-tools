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
package io.micronaut.graphql.tools.codegen.download;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A strict JSON reader (RFC 8259) for the response of a server, and the writer of one string. The codegen module has no JSON
 * library and the build-tool classpaths must not gain one, and the introspection result needs only objects, arrays, strings,
 * booleans and null. An object is a {@link Map} that keeps the order of the text, an array a {@link List}, a number a
 * {@link Long} when it is integral and fits, otherwise a {@link BigDecimal}.
 */
final class Json {

    /** Deep enough for any introspection result, whose nesting is bounded by the type references, and shallow enough for the stack. */
    private static final int MAX_DEPTH = 256;

    private final String text;
    private int position;

    private Json(String text) {
        this.text = text;
    }

    /**
     * Reads a document.
     *
     * @param text the JSON text
     * @return the value of the document
     * @throws ParseException when the text is not JSON, with the position of the first error
     */
    static Object parse(String text) {
        Json reader = new Json(text);
        reader.skipWhitespace();
        Object value = reader.value(0);
        reader.skipWhitespace();
        if (reader.position != text.length()) {
            throw reader.error("unexpected content after the value");
        }
        return value;
    }

    /**
     * Reads the escapes of JSON strings in a text that is not a document, such as the excerpt of a body, so that a secret that the
     * server wrote as {@code \/} or {@code \u00e9} matches again. It is for display and for redaction only, and it leaves
     * anything that is not a valid escape as it is.
     *
     * @param text the text
     * @return the text with {@code \" \\ \/ \b \f \n \r \t} and {@code \\uXXXX} (also a surrogate pair) read
     */
    static String unescape(String text) {
        if (text.indexOf('\\') < 0) {
            return text;
        }
        StringBuilder result = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c != '\\' || i + 1 >= text.length()) {
                result.append(c);
                i++;
                continue;
            }
            char next = text.charAt(i + 1);
            int simple = "\"\\/bfnrt".indexOf(next);
            if (simple >= 0) {
                result.append("\"\\/\b\f\n\r\t".charAt(simple));
                i += 2;
            } else if (next == 'u' && i + 6 <= text.length() && isHex(text, i + 2, i + 6)) {
                result.append((char) Integer.parseInt(text.substring(i + 2, i + 6), 16));
                i += 6;
            } else {
                result.append(c);
                i++;
            }
        }
        return result.toString();
    }

    private static boolean isHex(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            if (Character.digit(text.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Writes a string as a JSON string literal.
     *
     * @param value the text
     * @return the literal, with its quotes
     */
    static String quote(String value) {
        StringBuilder quoted = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> quoted.append("\\\"");
                case '\\' -> quoted.append("\\\\");
                case '\n' -> quoted.append("\\n");
                case '\r' -> quoted.append("\\r");
                case '\t' -> quoted.append("\\t");
                default -> {
                    if (c < 0x20) {
                        quoted.append(String.format("\\u%04x", (int) c));
                    } else {
                        quoted.append(c);
                    }
                }
            }
        }
        return quoted.append('"').toString();
    }

    private Object value(int depth) {
        if (depth > MAX_DEPTH) {
            throw error("nested deeper than " + MAX_DEPTH + " levels");
        }
        if (position >= text.length()) {
            throw error("unexpected end of the text");
        }
        char c = text.charAt(position);
        return switch (c) {
            case '{' -> object(depth);
            case '[' -> array(depth);
            case '"' -> string();
            case 't' -> literal("true", Boolean.TRUE);
            case 'f' -> literal("false", Boolean.FALSE);
            case 'n' -> literal("null", null);
            default -> {
                if (c == '-' || (c >= '0' && c <= '9')) {
                    yield number();
                }
                throw error("unexpected character '" + printable(c) + "'");
            }
        };
    }

    private Map<String, Object> object(int depth) {
        position++;
        Map<String, Object> members = new LinkedHashMap<>();
        skipWhitespace();
        if (peek('}')) {
            position++;
            return members;
        }
        while (true) {
            skipWhitespace();
            if (position >= text.length()) {
                throw error("unexpected end of the text");
            }
            if (!peek('"')) {
                throw error("an object member needs a name in double quotes");
            }
            String name = string();
            skipWhitespace();
            expect(':');
            skipWhitespace();
            members.put(name, value(depth + 1));
            skipWhitespace();
            if (peek(',')) {
                position++;
            } else {
                expect('}');
                return members;
            }
        }
    }

    private List<Object> array(int depth) {
        position++;
        List<Object> elements = new ArrayList<>();
        skipWhitespace();
        if (peek(']')) {
            position++;
            return elements;
        }
        while (true) {
            skipWhitespace();
            elements.add(value(depth + 1));
            skipWhitespace();
            if (peek(',')) {
                position++;
            } else {
                expect(']');
                return elements;
            }
        }
    }

    private String string() {
        position++;
        StringBuilder value = new StringBuilder();
        while (position < text.length()) {
            char c = text.charAt(position++);
            if (c == '"') {
                return value.toString();
            }
            if (c < 0x20) {
                throw error("a control character in a string must be escaped");
            }
            if (c != '\\') {
                value.append(c);
                continue;
            }
            if (position >= text.length()) {
                break;
            }
            char escape = text.charAt(position++);
            switch (escape) {
                case '"', '\\', '/' -> value.append(escape);
                case 'b' -> value.append('\b');
                case 'f' -> value.append('\f');
                case 'n' -> value.append('\n');
                case 'r' -> value.append('\r');
                case 't' -> value.append('\t');
                case 'u' -> value.append(unicode());
                default -> throw error("an unknown escape '\\" + printable(escape) + "'");
            }
        }
        throw error("a string is not closed");
    }

    private char unicode() {
        if (position + 4 > text.length()) {
            throw error("a \\u escape needs four hexadecimal digits");
        }
        int code = 0;
        for (int i = 0; i < 4; i++) {
            int digit = Character.digit(text.charAt(position + i), 16);
            if (digit < 0) {
                throw error("a \\u escape needs four hexadecimal digits");
            }
            code = code * 16 + digit;
        }
        position += 4;
        return (char) code;
    }

    private Object number() {
        int start = position;
        if (peek('-')) {
            position++;
        }
        if (peek('0')) {
            position++;
        } else if (digit()) {
            digits();
        } else {
            throw error("a number needs a digit");
        }
        boolean integral = true;
        if (peek('.')) {
            integral = false;
            position++;
            if (!digit()) {
                throw error("a fraction needs a digit");
            }
            digits();
        }
        if (peek('e') || peek('E')) {
            integral = false;
            position++;
            if (peek('+') || peek('-')) {
                position++;
            }
            if (!digit()) {
                throw error("an exponent needs a digit");
            }
            digits();
        }
        BigDecimal number;
        try {
            number = new BigDecimal(text.substring(start, position));
        } catch (NumberFormatException e) {
            // an exponent that does not fit an int, which is valid JSON but no number that a schema holds
            throw error("the number is out of range");
        }
        if (integral) {
            try {
                return number.longValueExact();
            } catch (ArithmeticException tooLarge) {
                return number;
            }
        }
        return number;
    }

    private Object literal(String word, Object value) {
        if (!text.startsWith(word, position)) {
            throw error("unexpected character '" + printable(text.charAt(position)) + "'");
        }
        position += word.length();
        return value;
    }

    private void digits() {
        while (digit()) {
            position++;
        }
    }

    private boolean digit() {
        return position < text.length() && text.charAt(position) >= '0' && text.charAt(position) <= '9';
    }

    private boolean peek(char c) {
        return position < text.length() && text.charAt(position) == c;
    }

    private void expect(char c) {
        if (position >= text.length()) {
            throw error("unexpected end of the text");
        }
        if (!peek(c)) {
            throw error("expected '" + c + "'");
        }
        position++;
    }

    private void skipWhitespace() {
        while (position < text.length()) {
            char c = text.charAt(position);
            if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
                return;
            }
            position++;
        }
    }

    private ParseException error(String message) {
        return new ParseException(message + " at character " + position);
    }

    private static String printable(char c) {
        return c < 0x20 || c > 0x7e ? String.format("\\u%04x", (int) c) : String.valueOf(c);
    }

    /** The text is not JSON. The message never holds the text itself, which can be a page that echoes a request. */
    static final class ParseException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        ParseException(String message) {
            super(message);
        }
    }
}
