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
package io.micronaut.graphql.tools.codegen;

import java.util.Map;

/**
 * The text conversions of the Kotlin emitter: the Java syntax of an annotation member value (the syntax of the annotation options)
 * written as Kotlin, and the reason of a deprecation, which the IR holds escaped for a documentation comment, written as a string.
 */
final class KotlinSyntax {

    private static final Map<String, String> PRIMITIVES = Map.of(
            "int", "Int", "long", "Long", "short", "Short", "byte", "Byte",
            "double", "Double", "float", "Float", "boolean", "Boolean", "char", "Char");

    private KotlinSyntax() {
    }

    /**
     * Writes the Java source of an annotation value as Kotlin: the braces of an array become brackets, {@code X.class} becomes
     * {@code X::class} with the referenced type translated (a primitive keyword becomes its Kotlin type, {@code T[]} becomes {@code Array<T>} and {@code int[]} becomes {@code IntArray}), a nested annotation loses its {@code @} (Kotlin writes it as a constructor call) and a dollar sign in a string is escaped. The rest of a string or character literal stays as it is.
     *
     * @param java the Java source of the value
     * @return the Kotlin source
     */
    static String annotationValue(String java) {
        StringBuilder out = new StringBuilder(java.length());
        char quote = 0;
        for (int i = 0; i < java.length(); i++) {
            char c = java.charAt(i);
            if (quote != 0) {
                if (c == '$' && quote == '"') {
                    out.append("\\$");
                    continue;
                }
                out.append(c);
                if (c == '\\' && i + 1 < java.length()) {
                    out.append(java.charAt(++i));
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '@') {
                continue;
            } else if (c == '"' || c == '\'') {
                quote = c;
                out.append(c);
            } else if (c == '{') {
                out.append('[');
            } else if (c == '}') {
                out.append(']');
            } else if (c == '.' && java.startsWith(".class", i) && !isIdentifierPart(java, i + ".class".length())) {
                classLiteralType(out);
                out.append("::class");
                i += ".class".length() - 1;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static void classLiteralType(StringBuilder out) {
        int end = out.length();
        int dimensions = 0;
        while (end >= 2 && out.charAt(end - 1) == ']' && out.charAt(end - 2) == '[') {
            end -= 2;
            dimensions++;
        }
        int start = end;
        while (start > 0 && (Character.isJavaIdentifierPart(out.charAt(start - 1)) || out.charAt(start - 1) == '.')) {
            start--;
        }
        String type = out.substring(start, end);
        String primitive = PRIMITIVES.get(type);
        String element = primitive != null ? primitive : type;
        if (dimensions > 0 && primitive != null) {
            element = primitive + "Array";
            dimensions--;
        }
        for (int d = 0; d < dimensions; d++) {
            element = "Array<" + element + ">";
        }
        out.setLength(start);
        out.append(element);
    }

    private static boolean isIdentifierPart(String text, int index) {
        return index < text.length() && Character.isJavaIdentifierPart(text.charAt(index));
    }

    /**
     * Undoes the character references of the documentation escape, so that a deprecation reason is the text of the schema again.
     *
     * @param escaped the reason as the IR holds it
     * @return the reason
     */
    static String unescapeDocumentation(String escaped) {
        StringBuilder out = new StringBuilder(escaped.length());
        int i = 0;
        while (i < escaped.length()) {
            if (escaped.charAt(i) == '&') {
                String reference = referenceAt(escaped, i);
                if (reference != null) {
                    char decoded = switch (reference) {
                        case "&amp;" -> '&';
                        case "&lt;" -> '<';
                        case "&#64;" -> '@';
                        case "&#92;" -> '\\';
                        case "&#47;" -> '/';
                        default -> '*';
                    };
                    out.append(decoded);
                    i += reference.length();
                    continue;
                }
            }
            out.append(escaped.charAt(i));
            i++;
        }
        return out.toString();
    }

    private static String referenceAt(String text, int index) {
        for (String reference : new String[] {"&amp;", "&lt;", "&#64;", "&#92;", "&#47;", "&#42;"}) {
            if (text.startsWith(reference, index)) {
                return reference;
            }
        }
        return null;
    }
}
