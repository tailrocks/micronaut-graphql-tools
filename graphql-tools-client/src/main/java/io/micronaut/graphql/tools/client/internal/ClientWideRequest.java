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
import io.micronaut.http.MutableHttpHeaders;
import io.micronaut.http.MutableHttpRequest;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * What a client from the builder does to every request before the session and the customizer of the call: it sets its client-wide
 * headers, then runs its client-wide customizer. The headers are read into arrays when the client is built, so a call allocates nothing
 * for them.
 */
@Internal
final class ClientWideRequest implements Consumer<MutableHttpRequest<?>> {

    private final String[] names;
    private final String[] values;
    private final Consumer<MutableHttpRequest<?>>[] customizers;

    private ClientWideRequest(String[] names, String[] values, Consumer<MutableHttpRequest<?>>[] customizers) {
        this.names = names;
        this.values = values;
        this.customizers = customizers;
    }

    /**
     * Creates the step for a client.
     *
     * @param headers     the client-wide headers, with distinct names
     * @param customizers the client-wide customizers, in the order in which they run
     * @return the step, or {@code null} when there is neither a header nor a customizer, so that a call has nothing to run
     */
    @SuppressWarnings("unchecked")
    static @Nullable ClientWideRequest of(Map<String, String> headers, List<Consumer<MutableHttpRequest<?>>> customizers) {
        if (headers.isEmpty() && customizers.isEmpty()) {
            return null;
        }
        return new ClientWideRequest(headers.keySet().toArray(new String[0]), headers.values().toArray(new String[0]),
                customizers.toArray(new Consumer[0]));
    }

    @Override
    public void accept(MutableHttpRequest<?> http) {
        if (names.length > 0) {
            MutableHttpHeaders headers = http.getHeaders();
            for (int i = 0; i < names.length; i++) {
                headers.set(names[i], values[i]);
            }
        }
        for (Consumer<MutableHttpRequest<?>> customizer : customizers) {
            customizer.accept(http);
        }
    }
}
