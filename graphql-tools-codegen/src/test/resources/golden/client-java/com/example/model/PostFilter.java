package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import java.time.OffsetDateTime;
import java.util.List;
import javax.annotation.processing.Generated;

@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record PostFilter(
        @NonNull InputValue<String> text,
        @NonNull InputValue<Integer> minLikes,
        @NonNull InputValue<Role> role,
        @NonNull InputValue<OffsetDateTime> since,
        @NonNull InputValue<List<String>> tags
) {
    public PostFilter(@NonNull InputValue<String> text, @NonNull InputValue<Integer> minLikes, @NonNull InputValue<Role> role,
            @NonNull InputValue<OffsetDateTime> since, @NonNull InputValue<List<String>> tags) {
        this.text = text == null ? InputValue.omitted() : text;
        this.minLikes = minLikes == null ? InputValue.omitted() : minLikes;
        this.role = role == null ? InputValue.omitted() : role;
        this.since = since == null ? InputValue.omitted() : since;
        this.tags = tags == null ? InputValue.omitted() : tags;
    }
}
