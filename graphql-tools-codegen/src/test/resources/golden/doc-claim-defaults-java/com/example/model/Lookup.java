package com.example.model;

import io.micronaut.core.annotation.Introspected;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public record Lookup(
        @Nullable String id,
        @Nullable String email
) {
}
