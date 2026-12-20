package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.time.LocalDate;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * A person to contact.
 * Ends a comment with *&#47; here.
 *
 * @param name The display name.
 * @param oldName Deprecated: Use name.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public record Contact(
        String name,
        @Nullable String email,
        @Nullable Integer age,
        int years,
        double score,
        boolean active,
        @Nullable Double ratio,
        @Nullable Boolean flag,
        @Nullable Color color,
        int level,
        @Nullable List<String> tags,
        @Nullable List<@Nullable String> aliases,
        List<List<Integer>> grid,
        @Nullable Address address,
        @Nullable LocalDate born,
        @Deprecated @Nullable String oldName
) {
}
