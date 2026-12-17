package com.example.compat.model;

import io.micronaut.graphql.tools.client.ScalarCodec;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Encoder;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import javax.annotation.processing.Generated;

/**
 * Reads and writes the scalar {@code LocalDate} as a JSON string: the class {@code java.time.LocalDate} in the form {@code STRING}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Singleton
public final class LocalDateWire extends ScalarCodec<LocalDate> {
    public LocalDateWire() {
        super(LocalDate.class);
    }

    @Override
    protected void write(Encoder encoder, LocalDate value) throws IOException {
        encoder.encodeString(DateTimeFormatter.ISO_LOCAL_DATE.format(value));
    }

    @Override
    protected LocalDate read(Decoder decoder) throws IOException {
        return LocalDate.parse(decoder.decodeString());
    }
}
