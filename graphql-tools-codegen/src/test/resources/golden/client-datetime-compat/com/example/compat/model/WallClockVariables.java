package com.example.compat.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.serde.annotation.Serdeable;
import java.time.LocalDateTime;
import javax.annotation.processing.Generated;

/**
 * The variables of the operation {@code WallClock}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record WallClockVariables(
        @Serdeable.Serializable(using = LocalDateTimeWire.class) @Serdeable.Deserializable(using = LocalDateTimeWire.class) LocalDateTime dateTime
) {
}
