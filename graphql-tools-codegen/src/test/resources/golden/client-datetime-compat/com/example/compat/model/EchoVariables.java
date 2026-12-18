package com.example.compat.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.serde.annotation.Serdeable;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.Date;
import javax.annotation.processing.Generated;

/**
 * The variables of the operation {@code Echo}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record EchoVariables(
        @Serdeable.Serializable(using = LocalDateWire.class) @Serdeable.Deserializable(using = LocalDateWire.class) LocalDate date,
        @Serdeable.Serializable(using = LocalDateTimeWire.class) @Serdeable.Deserializable(using = LocalDateTimeWire.class) LocalDateTime dateTime,
        @Serdeable.Serializable(using = LocalTimeWire.class) @Serdeable.Deserializable(using = LocalTimeWire.class) LocalTime time,
        @Serdeable.Serializable(using = OffsetDateTimeWire.class) @Serdeable.Deserializable(using = OffsetDateTimeWire.class) OffsetDateTime offsetDateTime,
        @Serdeable.Serializable(using = YearMonthWire.class) @Serdeable.Deserializable(using = YearMonthWire.class) YearMonth month,
        @Serdeable.Serializable(using = DurationWire.class) @Serdeable.Deserializable(using = DurationWire.class) Duration duration,
        @Serdeable.Serializable(using = DateWire.class) @Serdeable.Deserializable(using = DateWire.class) Date moment
) {
}
