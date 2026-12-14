package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import javax.annotation.processing.Generated;

/**
 * The variables of the operation {@code Books}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record BooksVariables(
        @NonNull InputValue<Status> status,
        @NonNull InputValue<Integer> first,
        boolean withAuthor
) {
    public BooksVariables(@NonNull InputValue<Status> status, @NonNull InputValue<Integer> first, boolean withAuthor) {
        this.status = status == null ? InputValue.omitted() : status;
        this.first = first == null ? InputValue.omitted() : first;
        this.withAuthor = withAuthor;
    }
}
