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
package io.micronaut.graphql.tools.client.internal;

import io.micronaut.core.annotation.Internal;
import io.micronaut.http.MutableHttpHeaders;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The headers of a session at one moment. The value never changes: a change makes a new value, which the session publishes with one
 * write, so a call that reads the session once sees one whole set of headers without a lock. The names and values are also kept in
 * arrays, so that applying them to a request allocates nothing.
 */
@Internal
final class SessionHeaders {

    static final SessionHeaders EMPTY = new SessionHeaders(Map.of());

    private final Map<String, String> view;
    private final String[] names;
    private final String[] values;

    private SessionHeaders(Map<String, String> headers) {
        this.view = headers.isEmpty() ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        this.names = view.keySet().toArray(new String[0]);
        this.values = view.values().toArray(new String[0]);
    }

    /**
     * Creates the headers of a session from headers that were checked.
     *
     * @param headers the headers, copied
     * @return the headers, in the order of the map
     */
    static SessionHeaders of(Map<String, String> headers) {
        return headers.isEmpty() ? EMPTY : new SessionHeaders(headers);
    }

    /**
     * Returns these headers with a header set. A header of the same name in any case is replaced in its place.
     *
     * @param name  the name
     * @param value the value
     * @return the new headers
     */
    SessionHeaders with(String name, String value) {
        LinkedHashMap<String, String> changed = new LinkedHashMap<>();
        boolean replaced = false;
        for (int i = 0; i < names.length; i++) {
            if (!names[i].equalsIgnoreCase(name)) {
                changed.put(names[i], values[i]);
            } else if (!replaced) {
                changed.put(name, value);
                replaced = true;
            }
        }
        if (!replaced) {
            changed.put(name, value);
        }
        return new SessionHeaders(changed);
    }

    /**
     * Returns these headers without the header of the name in any case.
     *
     * @param name the name
     * @return the new headers, or these when no header has the name
     */
    SessionHeaders without(String name) {
        LinkedHashMap<String, String> changed = new LinkedHashMap<>();
        for (int i = 0; i < names.length; i++) {
            if (!names[i].equalsIgnoreCase(name)) {
                changed.put(names[i], values[i]);
            }
        }
        return changed.size() == names.length ? this : of(changed);
    }

    /**
     * Sets each header on a request, replacing a header of the same name that the request has.
     *
     * @param target the headers of the request
     */
    void applyTo(MutableHttpHeaders target) {
        for (int i = 0; i < names.length; i++) {
            target.set(names[i], values[i]);
        }
    }

    /**
     * @return the headers as an unmodifiable map in the order in which they were set
     */
    Map<String, String> asMap() {
        return view;
    }
}
