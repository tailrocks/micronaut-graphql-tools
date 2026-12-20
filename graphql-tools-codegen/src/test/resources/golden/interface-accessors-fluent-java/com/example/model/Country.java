package com.example.model;

import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.core.annotation.Nullable;
import java.util.List;
import javax.annotation.processing.Generated;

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
