package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.util.List;
import java.util.UUID;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public record ItemInput(
        UUID key,
        @Nullable List<UUID> others
) {
}
