package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * A record that a hand-written class wraps.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public non-sealed interface Entity extends Node {
    String getId();

    /**
     * The display name.
     */
    String getName();

    @Nullable String getNickname();

    List<String> getTags();

    /**
     * @deprecated Use name.
     */
    @Deprecated
    @Nullable String getOldName();
}
