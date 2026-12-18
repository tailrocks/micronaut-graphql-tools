package com.example.compat.model;

import io.micronaut.graphql.tools.client.ScalarCodec;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Encoder;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.time.Duration;
import javax.annotation.processing.Generated;

/**
 * Reads and writes the scalar {@code Duration} as a JSON string: the class {@code java.time.Duration} in the form {@code STRING}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Singleton
public final class DurationWire extends ScalarCodec<Duration> {
    public DurationWire() {
        super(Duration.class);
    }

    @Override
    protected void write(Encoder encoder, Duration value) throws IOException {
        encoder.encodeString(value.toString());
    }

    @Override
    protected Duration read(Decoder decoder) throws IOException {
        return Duration.parse(decoder.decodeString());
    }
}
