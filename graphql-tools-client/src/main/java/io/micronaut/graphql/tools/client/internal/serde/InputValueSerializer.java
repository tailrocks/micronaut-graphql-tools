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
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.Encoder;
import io.micronaut.serde.Serializer;
import jakarta.inject.Singleton;

import java.io.IOException;

/**
 * Encodes an {@link InputValue}: the value with the serializer of its type argument, or {@code null}. An omitted value is empty and
 * absent, so a serializer of an object leaves its key out when the property is included only if it is not empty or not absent (the
 * default inclusion of Micronaut Serialization); the generated records ask for it explicitly.
 */
@Internal
@Singleton
final class InputValueSerializer implements Serializer<InputValue<?>> {

    @SuppressWarnings("unchecked")
    @Override
    public void serialize(Encoder encoder, EncoderContext context, Argument<? extends InputValue<?>> type, InputValue<?> value)
            throws IOException {
        Object held = OmittedEntries.remove(value.getValue());
        if (held == null) {
            encoder.encodeNull();
            return;
        }
        Argument<Object> declared = (Argument<Object>) type.getFirstTypeVariable().filter(argument -> argument.getType() != Object.class)
                .orElseGet(() -> Argument.of((Class<Object>) held.getClass()));
        context.findSerializer(declared).createSpecific(context, declared).serialize(encoder, context, declared, held);
    }

    @Override
    public boolean isEmpty(EncoderContext context, InputValue<?> value) {
        return value.isOmitted();
    }

    @Override
    public boolean isAbsent(EncoderContext context, InputValue<?> value) {
        return value.isOmitted();
    }
}
