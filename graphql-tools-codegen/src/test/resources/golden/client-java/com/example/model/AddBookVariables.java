package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import javax.annotation.processing.Generated;

/**
 * The variables of the operation {@code AddBook}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record AddBookVariables(
        BookInput input,
        @NonNull InputValue<Boolean> dryRun
) {
    public AddBookVariables(BookInput input, @NonNull InputValue<Boolean> dryRun) {
        this.input = input;
        this.dryRun = dryRun == null ? InputValue.omitted() : dryRun;
    }
}
