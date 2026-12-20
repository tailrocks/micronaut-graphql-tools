package com.example.model;

import io.micronaut.core.annotation.Introspected;
import javax.annotation.processing.Generated;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public record Item(
        String id,
        String label,
        boolean active
) implements Node {
}
