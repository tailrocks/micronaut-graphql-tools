package com.example.second.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import javax.annotation.processing.Generated;

/**
 * The variables of the operation {@code Echo}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record EchoVariables(
        @Serdeable.Serializable(using = YearMonthWire.class) @Serdeable.Deserializable(using = YearMonthWire.class) YearMonth month,
        @Serdeable.Serializable(using = DecimalWire.class) @Serdeable.Deserializable(using = DecimalWire.class) BigDecimal amount,
        @Serdeable.Serializable(using = BigWire.class) @Serdeable.Deserializable(using = BigWire.class) BigInteger big,
        @Serdeable.Serializable(using = MomentWire.class) @Serdeable.Deserializable(using = MomentWire.class) Instant moment,
        @NonNull @Serdeable.Serializable(using = YearMonthWire.class) @Serdeable.Deserializable(using = YearMonthWire.class) InputValue<List<YearMonth>> months
) {
    public EchoVariables(@Serdeable.Serializable(using = YearMonthWire.class) @Serdeable.Deserializable(using = YearMonthWire.class) YearMonth month,
            @Serdeable.Serializable(using = DecimalWire.class) @Serdeable.Deserializable(using = DecimalWire.class) BigDecimal amount,
            @Serdeable.Serializable(using = BigWire.class) @Serdeable.Deserializable(using = BigWire.class) BigInteger big,
            @Serdeable.Serializable(using = MomentWire.class) @Serdeable.Deserializable(using = MomentWire.class) Instant moment,
            @NonNull @Serdeable.Serializable(using = YearMonthWire.class) @Serdeable.Deserializable(using = YearMonthWire.class) InputValue<List<YearMonth>> months) {
        this.month = month;
        this.amount = amount;
        this.big = big;
        this.moment = moment;
        this.months = months == null ? InputValue.omitted() : months;
    }
}
