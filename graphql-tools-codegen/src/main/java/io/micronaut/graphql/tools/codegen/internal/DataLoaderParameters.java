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
package io.micronaut.graphql.tools.codegen.internal;

/**
 * The text form of one {@code dataLoaderParameters} value, {@code loaderName<Key, Value>}, shared by the validation and the lowering.
 *
 * @param name  the loader name, which is also the parameter name
 * @param key   the key class text
 * @param value the value class text
 */
public record DataLoaderParameters(String name, String key, String value) {

    /**
     * Splits {@code loaderName<Key, Value>}. The parts are not checked for being names.
     *
     * @param text the option value
     * @return the parts, or {@code null} when the text has no such shape or a type has type arguments
     */
    public static DataLoaderParameters parse(String text) {
        int open = text.indexOf('<');
        if (open <= 0 || !text.endsWith(">")) {
            return null;
        }
        String[] types = text.substring(open + 1, text.length() - 1).split(",", -1);
        if (types.length != 2) {
            return null;
        }
        return new DataLoaderParameters(text.substring(0, open).trim(), types[0].trim(), types[1].trim());
    }
}
