package com.example.compat.model;

import io.micronaut.graphql.tools.client.ScalarCodec;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Encoder;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.time.YearMonth;
import javax.annotation.processing.Generated;

/**
 * Reads and writes the scalar {@code YearMonth} as a JSON string: the class {@code java.time.YearMonth} in the form {@code STRING}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Singleton
public final class YearMonthWire extends ScalarCodec<YearMonth> {
    public YearMonthWire() {
        super(YearMonth.class);
    }

    @Override
    protected void write(Encoder encoder, YearMonth value) throws IOException {
        encoder.encodeString(value.toString());
    }

    @Override
    protected YearMonth read(Decoder decoder) throws IOException {
        return YearMonth.parse(decoder.decodeString());
    }
}
