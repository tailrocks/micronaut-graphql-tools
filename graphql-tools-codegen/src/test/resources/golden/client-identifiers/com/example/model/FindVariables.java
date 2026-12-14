package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import javax.annotation.processing.Generated;

/**
 * The variables of the operation {@code Find}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record FindVariables(
        @NonNull @JsonProperty("case") InputValue<Integer> case_,
        @NonNull @JsonProperty("OrderId") InputValue<String> orderId
) {
    public FindVariables(@NonNull @JsonProperty("case") InputValue<Integer> case_, @NonNull @JsonProperty("OrderId") InputValue<String> orderId) {
        this.case_ = case_ == null ? InputValue.omitted() : case_;
        this.orderId = orderId == null ? InputValue.omitted() : orderId;
    }
}
