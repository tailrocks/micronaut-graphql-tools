package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import javax.annotation.processing.Generated;

/**
 * The variables of the operation {@code GetUser}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record GetUserVariables(
        String id,
        @NonNull InputValue<Boolean> withPosts,
        @NonNull InputValue<Integer> first
) {
    public GetUserVariables(String id, @NonNull InputValue<Boolean> withPosts, @NonNull InputValue<Integer> first) {
        this.id = id;
        this.withPosts = withPosts == null ? InputValue.omitted() : withPosts;
        this.first = first == null ? InputValue.omitted() : first;
    }
}
