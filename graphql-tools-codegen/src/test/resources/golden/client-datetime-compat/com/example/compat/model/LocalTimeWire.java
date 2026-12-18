package com.example.compat.model;

import io.micronaut.graphql.tools.client.ScalarCodec;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Encoder;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import javax.annotation.processing.Generated;

/**
 * Reads and writes the scalar {@code LocalTime} as a JSON string: the class {@code java.time.LocalTime} in the form {@code STRING}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Singleton
public final class LocalTimeWire extends ScalarCodec<LocalTime> {
    public LocalTimeWire() {
        super(LocalTime.class);
    }

    @Override
    protected void write(Encoder encoder, LocalTime value) throws IOException {
        encoder.encodeString(DateTimeFormatter.ISO_LOCAL_TIME.format(value));
    }

    @Override
    protected LocalTime read(Decoder decoder) throws IOException {
        return LocalTime.parse(decoder.decodeString());
    }
}
