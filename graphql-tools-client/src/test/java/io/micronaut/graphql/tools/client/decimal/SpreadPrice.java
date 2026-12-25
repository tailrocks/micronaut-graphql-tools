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
package io.micronaut.graphql.tools.client.decimal;

import io.micronaut.core.type.Argument;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Deserializer;
import io.micronaut.serde.annotation.Serdeable;

import jakarta.inject.Singleton;

import java.io.IOException;

/**
 * A result that spreads a fragment in the {@code APOLLO_LEGACY} style: its reader takes the object as a JSON tree and reads the
 * fragment from the tree, as a generated reader does.
 *
 * @param price the fragment
 */
@Serdeable.Deserializable(using = SpreadPrice.Reader.class)
public record SpreadPrice(Price price) {

    /**
     * The reader of the result.
     */
    @Singleton
    public static final class Reader implements Deserializer<SpreadPrice> {

        private final JsonMapper mapper;

        public Reader(JsonMapper mapper) {
            this.mapper = mapper;
        }

        @Override
        public SpreadPrice deserialize(Decoder decoder, DecoderContext context, Argument<? super SpreadPrice> type) throws IOException {
            JsonNode node = decoder.decodeNode();
            return new SpreadPrice(mapper.readValueFromTree(node, Argument.of(Price.class)));
        }
    }
}
