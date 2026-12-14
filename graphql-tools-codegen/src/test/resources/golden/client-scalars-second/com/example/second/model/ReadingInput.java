package com.example.second.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import java.math.BigInteger;
import java.time.YearMonth;
import java.util.List;
import javax.annotation.processing.Generated;

@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record ReadingInput(
        @NonNull @Serdeable.Serializable(using = YearMonthWire.class) @Serdeable.Deserializable(using = YearMonthWire.class) InputValue<YearMonth> month,
        @NonNull @Serdeable.Serializable(using = BigWire.class) @Serdeable.Deserializable(using = BigWire.class) InputValue<BigInteger> big,
        @NonNull @Serdeable.Serializable(using = YearMonthWire.class) @Serdeable.Deserializable(using = YearMonthWire.class) InputValue<List<YearMonth>> months
) {
    public ReadingInput(
            @NonNull @Serdeable.Serializable(using = YearMonthWire.class) @Serdeable.Deserializable(using = YearMonthWire.class) InputValue<YearMonth> month,
            @NonNull @Serdeable.Serializable(using = BigWire.class) @Serdeable.Deserializable(using = BigWire.class) InputValue<BigInteger> big,
            @NonNull @Serdeable.Serializable(using = YearMonthWire.class) @Serdeable.Deserializable(using = YearMonthWire.class) InputValue<List<YearMonth>> months) {
        this.month = month == null ? InputValue.omitted() : month;
        this.big = big == null ? InputValue.omitted() : big;
        this.months = months == null ? InputValue.omitted() : months;
    }
}
