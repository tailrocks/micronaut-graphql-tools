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
package io.micronaut.graphql.tools.client;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.type.Argument;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.DelegatingDecoder;
import io.micronaut.serde.LimitingStream;
import io.micronaut.serde.support.util.JsonNodeDecoder;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * A number of a JSON tree that is also read as text. The decoder of a JSON tree of Micronaut Serialization 2 reads only a string
 * as a string, while the decoder of a JSON text reads a number as a string too, with its digits, which is what a
 * {@link ScalarCodec} relies on. A value is read from a tree when its object was buffered, such as a member of a union whose
 * {@code __typename} is not the first field. Every method but {@link #decodeString()} is that of the tree decoder.
 */
@Internal
final class TextualNumberDecoder implements Decoder {

    private final Decoder tree;
    private final Number number;

    private TextualNumberDecoder(Decoder tree, Number number) {
        this.tree = tree;
        this.number = number;
    }

    /**
     * @param decoder the decoder of one value that is not {@code null}
     * @return the decoder to read the value with: the given one, unless it reads a JSON tree
     * @throws IOException if the value cannot be taken from the tree
     */
    static Decoder of(Decoder decoder) throws IOException {
        Decoder source = decoder;
        while (source instanceof DelegatingDecoder delegating) {
            source = delegating.delegateForDecodeValue();
        }
        if (!(source instanceof JsonNodeDecoder)) {
            // a wrapper gives the decoder of a value once: read the value with what it gave
            return source;
        }
        JsonNode node = source.decodeNode();
        Decoder value = JsonNodeDecoder.create(node, LimitingStream.DEFAULT_LIMITS);
        return node.isNumber() ? new TextualNumberDecoder(value, node.getNumberValue()) : value;
    }

    @Override
    public String decodeString() throws IOException {
        tree.skipValue();
        return number.toString();
    }

    @Override
    public Decoder decodeArray(Argument<?> type) throws IOException {
        return tree.decodeArray(type);
    }

    @Override
    public boolean hasNextArrayValue() throws IOException {
        return tree.hasNextArrayValue();
    }

    @Override
    public Decoder decodeObject(Argument<?> type) throws IOException {
        return tree.decodeObject(type);
    }

    @Override
    public String decodeKey() throws IOException {
        return tree.decodeKey();
    }

    @Override
    public boolean decodeBoolean() throws IOException {
        return tree.decodeBoolean();
    }

    @Override
    public byte decodeByte() throws IOException {
        return tree.decodeByte();
    }

    @Override
    public short decodeShort() throws IOException {
        return tree.decodeShort();
    }

    @Override
    public char decodeChar() throws IOException {
        return tree.decodeChar();
    }

    @Override
    public Number decodeNumber() throws IOException {
        return tree.decodeNumber();
    }

    @Override
    public int decodeInt() throws IOException {
        return tree.decodeInt();
    }

    @Override
    public long decodeLong() throws IOException {
        return tree.decodeLong();
    }

    @Override
    public float decodeFloat() throws IOException {
        return tree.decodeFloat();
    }

    @Override
    public double decodeDouble() throws IOException {
        return tree.decodeDouble();
    }

    @Override
    public BigInteger decodeBigInteger() throws IOException {
        return tree.decodeBigInteger();
    }

    @Override
    public BigDecimal decodeBigDecimal() throws IOException {
        return tree.decodeBigDecimal();
    }

    @Override
    public byte[] decodeBinary() throws IOException {
        return tree.decodeBinary();
    }

    @Override
    public boolean decodeNull() throws IOException {
        return tree.decodeNull();
    }

    @Override
    public Object decodeArbitrary() throws IOException {
        return tree.decodeArbitrary();
    }

    @Override
    public JsonNode decodeNode() throws IOException {
        return tree.decodeNode();
    }

    @Override
    public Decoder decodeBuffer() throws IOException {
        return tree.decodeBuffer();
    }

    @Override
    public void skipValue() throws IOException {
        tree.skipValue();
    }

    @Override
    public void finishStructure(boolean consumeLeftElements) throws IOException {
        tree.finishStructure(consumeLeftElements);
    }

    @Override
    public IOException createDeserializationException(String message, Object invalidValue) {
        return tree.createDeserializationException(message, invalidValue);
    }
}
