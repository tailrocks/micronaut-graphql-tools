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
package io.micronaut.graphql.tools.codegen.schema;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The names that the legacy client style gives to the nested result types of an operation: the response key of a selection, singularised
 * when the selection is a list and capitalised. Two types of one operation that would get the same name are told apart by a counter that
 * the caller applies in document order, and the types of an inline fragment are named {@code As} and the type of its condition.
 */
final class LegacyNames {

    // in the order of definition; the last rule that matches wins
    private static final List<Rule> SINGULAR = List.of(
            new Rule("s$", ""),
            new Rule("(ss)$", "$1"),
            new Rule("([ti])a$", "$1um"),
            new Rule("(^analy)(sis|ses)$", "$1sis"),
            new Rule("([^f])ves$", "$1fe"),
            new Rule("(hive)s$", "$1"),
            new Rule("(tive)s$", "$1"),
            new Rule("([lr])ves$", "$1f"),
            new Rule("([^aeiouy]|qu)ies$", "$1y"),
            new Rule("(s)eries$", "$1eries"),
            new Rule("(m)ovies$", "$1ovie"),
            new Rule("(x|ch|ss|sh)es$", "$1"),
            new Rule("^(m|l)ice$", "$1ouse"),
            new Rule("(bus)(es)?$", "$1"),
            new Rule("(o)es$", "$1"),
            new Rule("(shoe)s$", "$1"),
            new Rule("(cris|test)(is|es)$", "$1is"),
            new Rule("^(a)x[ie]s$", "$1xis"),
            new Rule("(octop|vir)(us|i)$", "$1us"),
            new Rule("(alias|status)(es)?$", "$1"),
            new Rule("^(ox)en/$", "$1"),
            new Rule("(vert|ind)ices$", "$1ex"),
            new Rule("(matr)ices$", "$1ix"),
            new Rule("(quiz)zes$", "$1"),
            new Rule("(database)s$", "$1"));

    // singular and plural
    private static final List<String[]> IRREGULAR = List.of(
            new String[] {"person", "people"}, new String[] {"man", "men"}, new String[] {"child", "children"},
            new String[] {"sex", "sexes"}, new String[] {"move", "moves"}, new String[] {"zombie", "zombies"},
            new String[] {"goose", "geese"});

    private static final List<String> UNCOUNTABLE = List.of("equipment", "information", "rice", "money", "species", "series", "fish", "sheep",
            "jeans", "police");

    private static final List<String> EXCLUDED = List.of("data");

    private LegacyNames() {
    }

    // the name of the type of a selection: the response key, singularised for a list, with its first letter in upper case; leading
    // underscores stay in front of the capitalised rest; a key that singularises to nothing keeps its own name
    static String typeName(String responseKey, boolean list) {
        String singular = list ? singularize(responseKey) : responseKey;
        String name = singular.isEmpty() ? responseKey : singular;
        int underscores = 0;
        while (underscores < name.length() && name.charAt(underscores) == '_') {
            underscores++;
        }
        return name.substring(0, underscores) + capitalize(name.substring(underscores));
    }

    static String singularize(String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        if (UNCOUNTABLE.contains(lower) || EXCLUDED.contains(lower)) {
            return word;
        }
        boolean upper = !word.isEmpty() && Character.isUpperCase(word.charAt(0));
        for (String[] pair : IRREGULAR) {
            if (pair[1].equals(lower)) {
                return upper ? capitalize(pair[0]) : pair[0];
            }
        }
        for (int i = SINGULAR.size() - 1; i >= 0; i--) {
            Rule rule = SINGULAR.get(i);
            if (rule.pattern().matcher(word).find()) {
                return rule.pattern().matcher(word).replaceAll(rule.replacement());
            }
        }
        return word;
    }

    private static String capitalize(String name) {
        return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private record Rule(Pattern pattern, String replacement) {
        Rule(String pattern, String replacement) {
            this(Pattern.compile(pattern, Pattern.CASE_INSENSITIVE), replacement);
        }
    }
}
