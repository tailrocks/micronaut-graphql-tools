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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The text of an annotation that an option adds to generated code: a qualified class name, with an optional leading {@code @}, and
 * optional members in parentheses, written as in Java source ({@code com.example.Secured("ADMIN")} or
 * {@code com.example.Limit(max = 10, scope = "x")}). A member without a name is {@code value}. The text is checked syntactically
 * only; the class is not looked up. In a template of {@code directiveAnnotations} the text {@code {{name}}} is replaced by the value
 * of the directive argument {@code name}: inside a string literal the value is escaped for it, elsewhere it is written as it is.
 */
public final class AnnotationTemplate {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([_A-Za-z][_0-9A-Za-z]*)}}");
    private static final Pattern MEMBER = Pattern.compile("\\s*([A-Za-z_][A-Za-z_0-9]*)\\s*=(?!=)(.*)", Pattern.DOTALL);

    private final String className;
    private final List<Member> members;

    private AnnotationTemplate(String className, List<Member> members) {
        this.className = className;
        this.members = List.copyOf(members);
    }

    /**
     * Describes what is wrong with the text.
     *
     * @param text the text of an annotation
     * @return the problem, or {@code null} when the text is well formed
     */
    public static String problem(String text) {
        return parseOrProblem(text) instanceof String message ? message : null;
    }

    /**
     * Parses a text that {@link #problem(String)} accepts.
     *
     * @param text the text of an annotation
     * @return the template
     * @throws IllegalArgumentException when the text is not well formed
     */
    public static AnnotationTemplate parse(String text) {
        Object parsed = parseOrProblem(text);
        if (parsed instanceof String message) {
            throw new IllegalArgumentException(message);
        }
        return (AnnotationTemplate) parsed;
    }

    /**
     * The qualified class name.
     *
     * @return the name, without {@code @}
     */
    public String getClassName() {
        return className;
    }

    /**
     * The members in the order of the text.
     *
     * @return the members
     */
    public List<Member> getMembers() {
        return members;
    }

    /**
     * The names of the placeholders in the order of their first use.
     *
     * @return the names
     */
    public Set<String> getPlaceholders() {
        Set<String> names = new LinkedHashSet<>();
        for (Member member : members) {
            Matcher matcher = PLACEHOLDER.matcher(member.value());
            while (matcher.find()) {
                names.add(matcher.group(1));
            }
        }
        return names;
    }

    /**
     * Replaces the placeholders.
     *
     * @param arguments the value of each placeholder
     * @return the template without placeholders
     * @throws IllegalArgumentException when a placeholder has no value
     */
    public AnnotationTemplate resolve(Map<String, String> arguments) {
        List<Member> resolved = new ArrayList<>(members.size());
        for (Member member : members) {
            resolved.add(new Member(member.name(), substitute(member.value(), arguments)));
        }
        return new AnnotationTemplate(className, resolved);
    }

    private static String substitute(String value, Map<String, String> arguments) {
        StringBuilder out = new StringBuilder(value.length());
        char quote = 0;
        int i = 0;
        while (i < value.length()) {
            char c = value.charAt(i);
            if (quote != 0) {
                if (c == '\\' && i + 1 < value.length()) {
                    out.append(c).append(value.charAt(i + 1));
                    i += 2;
                    continue;
                }
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            }
            Matcher matcher = PLACEHOLDER.matcher(value).region(i, value.length());
            if (c == '{' && matcher.lookingAt()) {
                String argument = arguments.get(matcher.group(1));
                if (argument == null) {
                    throw new IllegalArgumentException("No value for the placeholder " + matcher.group(1));
                }
                out.append(quote == 0 ? argument : escape(argument));
                i = matcher.end();
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\'' -> out.append("\\'");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                // the line and paragraph separators, where JavaPoet breaks a line of code, inside a literal too, and the next line character
                case 0x2028 -> out.append("\\u2028");
                case 0x2029 -> out.append("\\u2029");
                case 0x85 -> out.append("\\u0085");
                default -> {
                    if (c < 0x20 || c == 0x7f) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private static Object parseOrProblem(String text) {
        String source = text.strip();
        if (source.startsWith("@")) {
            source = source.substring(1).stripLeading();
        }
        int open = source.indexOf('(');
        String name = (open < 0 ? source : source.substring(0, open)).strip();
        if (!name.contains(".") || !JavaNames.isQualifiedName(name)) {
            return "'" + text + "' must start with the qualified name of an annotation class such as com.example.Name.";
        }
        if (open < 0) {
            return new AnnotationTemplate(name, List.of());
        }
        if (!source.endsWith(")")) {
            return "'" + text + "' has an opening parenthesis without the closing one at the end.";
        }
        String body = source.substring(open + 1, source.length() - 1);
        List<String> parts = split(body);
        if (parts == null) {
            return "'" + text + "' has unbalanced parentheses, braces or brackets, or a string that does not end.";
        }
        List<Member> members = new ArrayList<>();
        for (String part : parts) {
            if (part.isBlank()) {
                if (parts.size() == 1) {
                    break;
                }
                return "'" + text + "' has an empty member.";
            }
            Matcher member = MEMBER.matcher(part);
            String memberName = "value";
            String value = part.strip();
            if (member.matches()) {
                memberName = member.group(1);
                value = member.group(2).strip();
            }
            if (value.isEmpty()) {
                return "'" + text + "' has the member '" + memberName + "' without a value.";
            }
            members.add(new Member(memberName, value));
        }
        String unmatched = unmatchedPlaceholder(body);
        if (unmatched != null) {
            return "'" + text + "' has the malformed placeholder '" + unmatched + "'; write {{argument}} with a GraphQL name.";
        }
        return new AnnotationTemplate(name, members);
    }

    private static String unmatchedPlaceholder(String body) {
        int from = 0;
        while (true) {
            int at = body.indexOf("{{", from);
            if (at < 0) {
                return null;
            }
            if (!PLACEHOLDER.matcher(body).region(at, body.length()).lookingAt()) {
                int end = body.indexOf("}}", at);
                return body.substring(at, end < 0 ? body.length() : end + 2);
            }
            from = at + 2;
        }
    }

    // splits at the commas outside brackets and literals; null when the brackets or a literal do not balance
    private static List<String> split(String body) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        StringBuilder stack = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (quote != 0) {
                current.append(c);
                if (c == '\\' && i + 1 < body.length()) {
                    current.append(body.charAt(++i));
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            switch (c) {
                case '"', '\'' -> {
                    quote = c;
                    current.append(c);
                }
                case '(', '[', '{' -> {
                    stack.append(c);
                    current.append(c);
                }
                case ')', ']', '}' -> {
                    char expected = c == ')' ? '(' : c == ']' ? '[' : '{';
                    if (stack.isEmpty() || stack.charAt(stack.length() - 1) != expected) {
                        return null;
                    }
                    stack.setLength(stack.length() - 1);
                    current.append(c);
                }
                case ',' -> {
                    if (stack.isEmpty()) {
                        parts.add(current.toString());
                        current.setLength(0);
                    } else {
                        current.append(c);
                    }
                }
                default -> current.append(c);
            }
        }
        if (quote != 0 || !stack.isEmpty()) {
            return null;
        }
        parts.add(current.toString());
        return parts;
    }

    /**
     * A member of an annotation.
     *
     * @param name  the member name
     * @param value the Java source of the value
     */
    public record Member(String name, String value) {

        /**
         * Creates a member.
         *
         * @param name the member name
         * @param value the Java source of the value
         */
        public Member {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(value, "value");
        }
    }
}
