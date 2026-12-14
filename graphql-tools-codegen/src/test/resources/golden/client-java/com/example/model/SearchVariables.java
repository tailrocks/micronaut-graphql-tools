package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import javax.annotation.processing.Generated;

/**
 * The variables of the operation {@code Search}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record SearchVariables(
        String text,
        @NonNull InputValue<PostFilter> filter
) {
    public SearchVariables(String text, @NonNull InputValue<PostFilter> filter) {
        this.text = text;
        this.filter = filter == null ? InputValue.omitted() : filter;
    }
}
