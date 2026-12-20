package com.example.model;

import com.example.Legacy;
import io.micronaut.core.annotation.Introspected;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * @param oldTitle Deprecated: No longer supported
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public record Book(
        @Legacy("No longer supported") @Deprecated @Nullable String oldTitle,
        @Nullable String title
) {
}
