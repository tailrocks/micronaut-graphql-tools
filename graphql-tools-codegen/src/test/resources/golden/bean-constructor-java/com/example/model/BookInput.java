package com.example.model;

import io.micronaut.core.annotation.Introspected;
import io.micronaut.core.annotation.Nullable;
import java.util.List;
import javax.annotation.processing.Generated;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public record BookInput(
        @Nullable String id,
        String title,
        @Nullable List<String> tags,
        @Nullable String note
) {
}
