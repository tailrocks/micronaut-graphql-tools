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
import io.micronaut.core.annotation.Nullable;

/**
 * What a header that the client sets for its callers may be: a name that is an HTTP token, a value that is ISO-8859-1 text without a
 * control character, and not the content type or the cookie, which the client and the cookie jar of a session own. The client-wide
 * headers of the builder and the headers that a live session sets are checked by these rules, so that the two cannot drift apart.
 */
@Internal
final class HeaderRules {

    /** The scope of a header of the builder, as the message of a refusal names it. */
    static final String CLIENT_WIDE = "client-wide";

    /** The scope of a header that a live session sets, as the message of a refusal names it. */
    static final String SESSION = "on a session";

    private HeaderRules() {
    }

    /**
     * Refuses a name that cannot be the name of a header that the client sets.
     *
     * @param name  the name
     * @param scope where the header is set, {@link #CLIENT_WIDE} or {@link #SESSION}
     * @throws IllegalArgumentException when the name is {@code null}, empty, not an HTTP token, {@code Content-Type} or {@code Cookie}
     */
    static void requireName(@Nullable String name, String scope) {
        if (name == null || !isToken(name)) {
            throw new IllegalArgumentException("A header name must be a non-empty HTTP token");
        }
        if (name.equalsIgnoreCase("Content-Type")) {
            throw new IllegalArgumentException("The header Content-Type cannot be set " + scope + ": the client sets the content type of each call");
        }
        if (name.equalsIgnoreCase("Cookie")) {
            throw new IllegalArgumentException("The header Cookie cannot be set " + scope + ": the cookie jar of a session owns the cookies");
        }
    }

    /**
     * Refuses a value that a header cannot carry.
     *
     * @param name  the name of the header, for the message
     * @param value the value
     * @throws IllegalArgumentException when the value is {@code null}, has a control character (a horizontal tab is allowed) or has a
     *                                  character above U+00FF; the message names the code point and the index of the first one
     */
    static void requireValue(String name, @Nullable String value) {
        if (value == null) {
            throw new IllegalArgumentException("The value of the header " + name + " must not be null");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < ' ' && c != '\t' || c >= 0x7f && c <= 0x9f) {
                throw new IllegalArgumentException("The value of the header " + name + " must not contain a control character (found U+"
                        + String.format("%04X", (int) c) + " at index " + i + ")");
            }
            if (c > 0xff) {
                int codePoint = value.codePointAt(i);
                throw new IllegalArgumentException("The value of the header " + name + " must be ISO-8859-1 text, but it contains U+"
                        + String.format("%04X", codePoint) + " at index " + i);
            }
        }
    }

    private static boolean isToken(String name) {
        if (name.isEmpty()) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean token = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || "!#$%&'*+-.^_`|~".indexOf(c) >= 0;
            if (!token) {
                return false;
            }
        }
        return true;
    }
}
