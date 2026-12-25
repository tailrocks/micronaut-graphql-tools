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

import io.micronaut.core.annotation.AnnotationClassValue;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.type.Argument;
import io.micronaut.inject.annotation.MutableAnnotationMetadata;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Deserializer;
import io.micronaut.serde.Encoder;
import io.micronaut.serde.Serializer;
import io.micronaut.serde.config.annotation.SerdeConfig;
import io.micronaut.serde.exceptions.SerdeException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The base of the codecs that the code generator writes for a custom scalar that has a wire form: a class that reads and writes the
 * JSON value of one scalar, such as a {@code java.time.YearMonth} as a string. A generated codec is a singleton bean that the record
 * components of its scalar name as their serializer and deserializer, so one client package can write a scalar differently from
 * another.
 *
 * <p>A codec handles the position of a component whatever its shape is: a value, a list of values at any depth, and an
 * {@link InputValue} of either, which is left out of a request when it is omitted. A subclass implements the two methods that read
 * and write one value. Reading is lenient about the JSON token: a codec that writes a string reads a number, and the other way round,
 * because both of them are read as the text of the value. A value that the subclass cannot read is a
 * {@link io.micronaut.serde.exceptions.SerdeException} that names the class.</p>
 *
 * @param <T> the Java type of the scalar
 * @since 1.0.0
 */
public abstract class ScalarCodec<T> implements Serializer<Object>, Deserializer<Object> {

    private final Class<T> type;

    /**
     * @param type the Java type of the scalar
     */
    protected ScalarCodec(@NonNull Class<T> type) {
        this.type = Objects.requireNonNull(type, "type");
    }

    /**
     * Writes one value.
     *
     * @param encoder the encoder
     * @param value   the value, not {@code null}
     * @throws IOException if the encoder fails
     */
    protected abstract void write(@NonNull Encoder encoder, @NonNull T value) throws IOException;

    /**
     * Reads one value, whose JSON value is not {@code null}. Read it as text with {@link Decoder#decodeString()}, which also accepts
     * a JSON number and keeps its digits.
     *
     * @param decoder the decoder
     * @return the value
     * @throws IOException if the decoder fails
     */
    @NonNull
    protected abstract T read(@NonNull Decoder decoder) throws IOException;

    /**
     * Gives an argument the codec of a scalar as its deserializer, so that a payload that is one scalar or a list of them, which has no record
     * component to name the codec, is read in the wire form of the scalar.
     *
     * @param argument the argument of the payload
     * @param codec    the codec class of the scalar
     * @param <T>      the type of the payload
     * @return the argument that is read by the codec
     */
    @NonNull
    @SuppressWarnings("unchecked")
    public static <T> Argument<T> using(@NonNull Argument<T> argument, @NonNull Class<? extends ScalarCodec<?>> codec) {
        Objects.requireNonNull(argument, "argument");
        Objects.requireNonNull(codec, "codec");
        MutableAnnotationMetadata metadata = new MutableAnnotationMetadata();
        metadata.addDeclaredAnnotation(SerdeConfig.class.getName(), Map.of(SerdeConfig.DESERIALIZER_CLASS, new AnnotationClassValue<>(codec)));
        return Argument.of(argument.getType(), argument.getName(), metadata, argument.getTypeParameters());
    }

    @Override
    public final void serialize(Encoder encoder, EncoderContext context, Argument<?> argument, Object value) throws IOException {
        if (value instanceof InputValue<?> input) {
            Object held = input.getValue();
            if (held == null) {
                encoder.encodeNull();
            } else {
                serialize(encoder, context, argument, held);
            }
        } else if (value instanceof Collection<?> items) {
            Encoder array = encoder.encodeArray(argument);
            for (Object item : items) {
                if (item == null) {
                    array.encodeNull();
                } else {
                    serialize(array, context, argument, item);
                }
            }
            array.finishStructure();
        } else {
            write(encoder, type.cast(value));
        }
    }

    @Override
    public final Object deserialize(Decoder decoder, DecoderContext context, Argument<? super Object> argument) throws IOException {
        try {
            return readShape(decoder, argument);
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new SerdeException("Cannot read a value of " + type.getName() + ": " + e.getMessage(), e);
        }
    }

    @Override
    public Object deserializeNullable(Decoder decoder, DecoderContext context, Argument<? super Object> argument) throws IOException {
        if (InputValue.class.equals(argument.getType())) {
            return decoder.decodeNull() ? InputValue.nullValue() : deserialize(decoder, context, argument);
        }
        return Deserializer.super.deserializeNullable(decoder, context, argument);
    }

    @Override
    public Object getDefaultValue(DecoderContext context, Argument<? super Object> argument) {
        return InputValue.class.equals(argument.getType()) ? InputValue.omitted() : Deserializer.super.getDefaultValue(context, argument);
    }

    private Object readShape(Decoder decoder, Argument<?> argument) throws IOException {
        if (argument.getType() == InputValue.class) {
            Argument<?> value = argument.getFirstTypeVariable().orElse(Argument.OBJECT_ARGUMENT);
            return InputValue.of(readShape(decoder, value));
        }
        if (Collection.class.isAssignableFrom(argument.getType())) {
            Argument<?> element = argument.getFirstTypeVariable().orElse(argument);
            Decoder array = decoder.decodeArray();
            List<Object> items = new ArrayList<>();
            while (array.hasNextArrayValue()) {
                items.add(array.decodeNull() ? null : readShape(array, element));
            }
            array.finishStructure();
            return items;
        }
        return read(TextualNumberDecoder.of(decoder));
    }

    @Override
    public final boolean isEmpty(EncoderContext context, Object value) {
        return value instanceof InputValue<?> input && input.isOmitted();
    }

    @Override
    public final boolean isAbsent(EncoderContext context, Object value) {
        return value instanceof InputValue<?> input && input.isOmitted();
    }
}
