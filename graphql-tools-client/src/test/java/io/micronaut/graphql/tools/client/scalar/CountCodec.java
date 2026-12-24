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
package io.micronaut.graphql.tools.client.scalar;

import io.micronaut.graphql.tools.client.ScalarCodec;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Encoder;

import jakarta.inject.Singleton;

import java.io.IOException;

/**
 * A codec of a long that reads the text of the value, as a generated codec does.
 */
@Singleton
public class CountCodec extends ScalarCodec<Long> {

    public CountCodec() {
        super(Long.class);
    }

    @Override
    protected void write(Encoder encoder, Long value) throws IOException {
        encoder.encodeLong(value);
    }

    @Override
    protected Long read(Decoder decoder) throws IOException {
        return Long.valueOf(decoder.decodeString());
    }
}
