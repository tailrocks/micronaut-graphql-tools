package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public record Patch(
        @Nullable String note,
        int rank,
        @Nullable List<String> tags,
        @Nullable Address address
) {
}
