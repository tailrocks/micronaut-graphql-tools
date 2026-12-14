package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import javax.annotation.processing.Generated;

/**
 * The variables of the operation {@code CreatePost}.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record CreatePostVariables(
        String title,
        @NonNull InputValue<String> body
) {
    public CreatePostVariables(String title, @NonNull InputValue<String> body) {
        this.title = title;
        this.body = body == null ? InputValue.omitted() : body;
    }
}
