package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import java.util.List;
import javax.annotation.processing.Generated;

/**
 * What the library needs to add a book.
 *
 * @param title The title of the book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record BookInput(
        String title,
        @NonNull InputValue<String> subtitle,
        @NonNull InputValue<Integer> pages,
        @NonNull InputValue<List<String>> tags,
        @NonNull InputValue<Status> status,
        @NonNull InputValue<BookInput> nested
) {
    public BookInput(String title, @NonNull InputValue<String> subtitle, @NonNull InputValue<Integer> pages, @NonNull InputValue<List<String>> tags,
            @NonNull InputValue<Status> status, @NonNull InputValue<BookInput> nested) {
        this.title = title;
        this.subtitle = subtitle == null ? InputValue.omitted() : subtitle;
        this.pages = pages == null ? InputValue.omitted() : pages;
        this.tags = tags == null ? InputValue.omitted() : tags;
        this.status = status == null ? InputValue.omitted() : status;
        this.nested = nested == null ? InputValue.omitted() : nested;
    }
}
