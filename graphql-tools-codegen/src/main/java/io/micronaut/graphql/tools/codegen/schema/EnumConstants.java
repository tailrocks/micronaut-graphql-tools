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

import io.micronaut.graphql.tools.codegen.Diagnostic;
import io.micronaut.graphql.tools.codegen.Language;
import io.micronaut.graphql.tools.codegen.Mode;
import io.micronaut.graphql.tools.codegen.Options;
import io.micronaut.graphql.tools.codegen.Origin;

import graphql.language.EnumValueDefinition;

import java.util.List;
import java.util.Set;

/**
 * The name of the constant of an enum value. A server model takes the entry of `identifierMappings`, else the schema name, and
 * reports the names that the output language refuses. A client has no option that renames a value: a constant that Java cannot
 * spell takes underscores until no value of the enum has its name, and the emitter keeps the name of the schema on the wire.
 */
final class EnumConstants {

    // every Kotlin enum class declares these already, so kotlinpoet or kotlinc refuses a constant of the same name
    private static final Set<String> KOTLIN_MEMBERS = Set.of("name", "ordinal", "entries");

    // Groovy adds or keeps these names in every enum, so groovyc refuses a constant of the same name
    private static final Set<String> GROOVY_MEMBERS = Set.of("MIN_VALUE", "MAX_VALUE", "metaClass");

    private EnumConstants() {
    }

    static String of(Lowering lowering, Options options, String type, List<EnumValueDefinition> values, String value,
                     Origin origin) {
        if (options.mode() == Mode.CLIENT) {
            return client(value, values);
        }
        String constant = lowering.checkMember("enum value", type, value, origin);
        if (options.language() == Language.KOTLIN && KOTLIN_MEMBERS.contains(constant)) {
            refuse(lowering, type + "." + value, constant, "a Kotlin enum class", origin);
        } else if (options.language() == Language.GROOVY && GROOVY_MEMBERS.contains(constant)) {
            refuse(lowering, type + "." + value, constant, "a Groovy enum", origin);
        }
        return constant;
    }

    private static void refuse(Lowering lowering, String key, String constant, String owner, Origin origin) {
        lowering.error(Diagnostic.RESERVED_NAME, "The enum value '" + key + "' (" + origin + ") cannot be generated as the constant "
                + constant + ": " + owner + " already has a member of this name. " + Lowering.RENAME_ADVICE + key + ".", origin);
    }

    private static String client(String name, List<EnumValueDefinition> values) {
        if (ReservedNames.languageOf(Language.JAVA, name) == null) {
            return name;
        }
        String constant = name + "_";
        while (isValue(constant, values)) {
            constant += "_";
        }
        return constant;
    }

    private static boolean isValue(String name, List<EnumValueDefinition> values) {
        return values.stream().anyMatch(value -> value.getName().equals(name));
    }
}
