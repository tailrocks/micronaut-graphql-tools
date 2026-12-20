package com.example.model;

import com.example.Legacy;
import io.micronaut.core.annotation.Introspected;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * @param oldValue Deprecated: Use value. *&#47; &amp;
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public record SearchFilter(
        @Legacy("Use value. */ &") @Deprecated @Nullable String oldValue,
        @Nullable String value
) {
}
