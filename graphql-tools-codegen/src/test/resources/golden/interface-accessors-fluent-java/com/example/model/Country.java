package com.example.model;

import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.Introspected;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * A country that a hand-written class wraps.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
@AccessorsStyle(
        readPrefixes = ""
)
public interface Country {
    String id();

    String name();

    String alpha2();

    boolean active();

    @Nullable String nickname();

    List<String> tags();
}
