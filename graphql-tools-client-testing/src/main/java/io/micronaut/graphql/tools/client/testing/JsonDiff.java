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
import io.micronaut.json.tree.JsonNode;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Compares two JSON trees by value and lists each path at which they differ: a pure function, with no mapper and no assertion. Numbers
 * are compared by numeric value, as {@link BigDecimal#compareTo} does, so {@code 1} and {@code 1.0} are equal and an int node equals a
 * long node of the same value; a number in a line is written as its node renders it. Every number that is too large for a double
 * reads as infinity, and therefore compares equal to every other such number of the same sign: {@code 1e999} equals {@code 2e999}. An
 * infinite double equals only a double that compares equal to it, and is a difference from any other number.
 */
final class JsonDiff {

    private static final Pattern PLAIN_NAME = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$-]*");

    private JsonDiff() {
    }

    /**
     * Lists the differences between the expected and the actual tree, one line for each path, in document order: the members of an
     * object are compared by name, whatever their order, and the elements of an array by index. A {@code null} tree is a member that is
     * absent, which is not the same as a JSON null.
     *
     * @param path     the path of the trees, such as {@code $.variables}
     * @param expected the expected tree, or {@code null} when it must be absent
     * @param actual   the actual tree, or {@code null} when it is absent
     * @return the lines, empty when the trees are equal
     */
    static List<String> differences(String path, @Nullable JsonNode expected, @Nullable JsonNode actual) {
        List<String> lines = new ArrayList<>();
        collect(path, expected, actual, lines);
        return lines;
    }

    private static void collect(String path, @Nullable JsonNode expected, @Nullable JsonNode actual, List<String> lines) {
        if (expected == null && actual == null) {
            return;
        }
        if (expected == null) {
            lines.add(path + ": unexpected, was " + JsonText.render(actual));
        } else if (actual == null) {
            lines.add(path + ": missing, expected " + JsonText.render(expected));
        } else if (expected.isObject() && actual.isObject()) {
            Set<String> seen = new HashSet<>();
            for (Map.Entry<String, JsonNode> member : expected.entries()) {
                seen.add(member.getKey());
                collect(path + member(member.getKey()), member.getValue(), actual.get(member.getKey()), lines);
            }
            for (Map.Entry<String, JsonNode> member : actual.entries()) {
                if (!seen.contains(member.getKey())) {
                    collect(path + member(member.getKey()), null, member.getValue(), lines);
                }
            }
        } else if (expected.isArray() && actual.isArray()) {
            int common = Math.min(expected.size(), actual.size());
            for (int i = 0; i < common; i++) {
                collect(path + "[" + i + "]", expected.get(i), actual.get(i), lines);
            }
            for (int i = common; i < expected.size(); i++) {
                collect(path + "[" + i + "]", expected.get(i), null, lines);
            }
            for (int i = common; i < actual.size(); i++) {
                collect(path + "[" + i + "]", null, actual.get(i), lines);
            }
        } else if (expected.isNumber() && actual.isNumber()) {
            if (!sameNumber(expected.getNumberValue(), actual.getNumberValue())) {
                lines.add(path + ": expected " + JsonText.render(expected) + " but was " + JsonText.render(actual));
            }
        } else if (!expected.equals(actual)) {
            lines.add(path + ": expected " + JsonText.render(expected) + " but was " + JsonText.render(actual));
        }
    }

    // Compares two numbers by value. A double that is not finite, which the mapper reads from a number such as 1e999, has no BigDecimal:
    // it equals only a double that is not finite and compares equal to it, and it differs from every other number.
    private static boolean sameNumber(Number expected, Number actual) {
        boolean expectedFinite = isFinite(expected);
        boolean actualFinite = isFinite(actual);
        if (!expectedFinite || !actualFinite) {
            return !expectedFinite && !actualFinite && Double.compare(expected.doubleValue(), actual.doubleValue()) == 0;
        }
        return decimal(expected).compareTo(decimal(actual)) == 0;
    }

    private static boolean isFinite(Number number) {
        return !(number instanceof Double || number instanceof Float) || Double.isFinite(number.doubleValue());
    }

    // the numeric value of a finite number, exact for an integer of any size and as precise as the node is for a fractional number
    private static BigDecimal decimal(Number value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        return value instanceof BigInteger integer ? new BigDecimal(integer) : new BigDecimal(value.toString());
    }

    // a plain name is a dot member, any other a quoted one: $.variables.id and $.variables['first name']
    private static String member(String name) {
        return PLAIN_NAME.matcher(name).matches() ? "." + name : "['" + escaped(name) + "']";
    }

    // a quote, a backslash and a character that is invisible or breaks a line are written as an escape, so that a path is one readable line
    private static String escaped(String name) {
        StringBuilder out = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '\'' -> out.append("\\'");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (isInvisible(c)) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    // a control character of ASCII (including DEL) or of C1 (which includes NEL), and the line and paragraph separators
    private static boolean isInvisible(char c) {
        return c < 0x20 || c >= 0x7f && c <= 0x9f || c == 0x2028 || c == 0x2029;
    }
}
