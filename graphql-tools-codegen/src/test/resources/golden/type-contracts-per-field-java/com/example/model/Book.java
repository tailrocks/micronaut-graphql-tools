package com.example.model;

import io.micronaut.core.annotation.Introspected;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * A book.
 *
 * @param price The price tag.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public record Book(
        String id,
        String title,
        @Nullable Author author,
        @Nullable Double price
) {
}
