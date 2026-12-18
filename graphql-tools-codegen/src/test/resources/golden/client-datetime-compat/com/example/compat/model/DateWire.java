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
import java.util.Date;
import javax.annotation.processing.Generated;

/**
 * Reads and writes the scalar {@code Date} as a JSON string with an ISO-8601 instant in UTC: the class {@code java.util.Date} in the form {@code UTC_INSTANT}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Singleton
public final class DateWire extends ScalarCodec<Date> {
    public DateWire() {
        super(Date.class);
    }

    @Override
    protected void write(Encoder encoder, Date value) throws IOException {
        encoder.encodeString(DateTimeFormatter.ISO_INSTANT.format(value.toInstant()));
    }

    @Override
    protected Date read(Decoder decoder) throws IOException {
        return Date.from(utcWallClock(decoder.decodeString()).toInstant(ZoneOffset.UTC));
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
