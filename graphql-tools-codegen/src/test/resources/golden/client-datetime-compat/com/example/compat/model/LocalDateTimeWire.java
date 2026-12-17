package com.example.compat.model;

import io.micronaut.graphql.tools.client.ScalarCodec;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Encoder;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import javax.annotation.processing.Generated;

/**
 * Reads and writes the scalar {@code LocalDateTime} as a JSON string with an ISO-8601 instant in UTC: the class {@code java.time.LocalDateTime} in the form {@code UTC_INSTANT}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Singleton
public final class LocalDateTimeWire extends ScalarCodec<LocalDateTime> {
    public LocalDateTimeWire() {
        super(LocalDateTime.class);
    }

    @Override
    protected void write(Encoder encoder, LocalDateTime value) throws IOException {
        encoder.encodeString(DateTimeFormatter.ISO_INSTANT.format(value.atOffset(ZoneOffset.UTC)));
    }

    @Override
    protected LocalDateTime read(Decoder decoder) throws IOException {
        return utcWallClock(decoder.decodeString());
    }

    private static LocalDateTime utcWallClock(String text) {
        for (DateTimeFormatter formatter : new DateTimeFormatter[] {DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC), DateTimeFormatter.ISO_LOCAL_DATE_TIME}) {
            try {
                return LocalDateTime.parse(text, formatter);
            } catch (DateTimeParseException ignored) {
                // the next shape
            }
        }
        return LocalDate.parse(text).atStartOfDay();
    }
}
