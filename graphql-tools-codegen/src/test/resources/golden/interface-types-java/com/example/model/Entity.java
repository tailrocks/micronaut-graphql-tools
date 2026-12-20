package com.example.model;

import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.Introspected;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * A record that a hand-written class wraps.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
@AccessorsStyle(
        readPrefixes = ""
)
public non-sealed interface Entity extends Node {
    String id();

    /**
     * The display name.
     */
    String name();

    @Nullable String nickname();

    List<String> tags();

    /**
     * @deprecated Use name.
     */
    @Deprecated
    @Nullable String oldName();
}
