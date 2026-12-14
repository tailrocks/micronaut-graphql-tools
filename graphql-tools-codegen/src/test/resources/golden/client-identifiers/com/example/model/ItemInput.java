package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import javax.annotation.processing.Generated;

@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record ItemInput(
        @JsonProperty("case") String case_,
        @NonNull @JsonProperty("class") InputValue<Integer> class_,
        @NonNull @JsonProperty("OrderId") InputValue<String> orderId,
        @NonNull @JsonProperty("ID") InputValue<String> iD
) {
    public ItemInput(@JsonProperty("case") String case_, @NonNull @JsonProperty("class") InputValue<Integer> class_,
            @NonNull @JsonProperty("OrderId") InputValue<String> orderId, @NonNull @JsonProperty("ID") InputValue<String> iD) {
        this.case_ = case_;
        this.class_ = class_ == null ? InputValue.omitted() : class_;
        this.orderId = orderId == null ? InputValue.omitted() : orderId;
        this.iD = iD == null ? InputValue.omitted() : iD;
    }
}
