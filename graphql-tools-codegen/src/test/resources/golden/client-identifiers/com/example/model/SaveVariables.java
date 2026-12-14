package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import javax.annotation.processing.Generated;

/**
 * The variables of the operation {@code Save}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record SaveVariables(
        ItemInput input,
        @NonNull @JsonProperty("default") InputValue<Boolean> default_
) {
    public SaveVariables(ItemInput input, @NonNull @JsonProperty("default") InputValue<Boolean> default_) {
        this.input = input;
        this.default_ = default_ == null ? InputValue.omitted() : default_;
    }
}
