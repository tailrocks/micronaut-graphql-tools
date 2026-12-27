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
package io.micronaut.graphql.tools.client.internal.serde;

import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.client.InputValue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Removes the map entries whose value is {@link InputValue#omitted()} before a value is written, because the map serializer of
 * Micronaut Serialization writes such an entry as {@code null}. It looks into maps and collections. What an {@code InputValue} holds
 * is left to {@link InputValueSerializer}, which calls this too.
 */
@Internal
final class OmittedEntries {

    private OmittedEntries() {
    }

    /**
     * @param value a value that is about to be written
     * @param <T>   its type
     * @return the value itself when it holds no such entry, otherwise a copy without them
     */
    @SuppressWarnings("unchecked")
    static <T> T remove(T value) {
        if (value instanceof Map<?, ?> map) {
            return (T) fromMap(map);
        }
        if (value instanceof Collection<?> collection) {
            return (T) fromCollection(collection);
        }
        return value;
    }

    private static Map<?, ?> fromMap(Map<?, ?> map) {
        Map<Object, Object> copy = null;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            Object value = entry.getValue();
            boolean omitted = value instanceof InputValue<?> input && input.isOmitted();
            Object kept = omitted ? value : remove(value);
            if (copy == null && (omitted || kept != value)) {
                copy = new LinkedHashMap<>(map);
            }
            if (omitted) {
                copy.remove(entry.getKey());
            } else if (kept != value) {
                copy.put(entry.getKey(), kept);
            }
        }
        return copy == null ? map : copy;
    }

    private static Collection<?> fromCollection(Collection<?> collection) {
        List<Object> copy = null;
        int index = 0;
        for (Object element : collection) {
            Object kept = remove(element);
            if (copy == null && kept != element) {
                copy = new ArrayList<>(collection);
            }
            if (kept != element) {
                copy.set(index, kept);
            }
            index++;
        }
        return copy == null ? collection : copy;
    }
}
