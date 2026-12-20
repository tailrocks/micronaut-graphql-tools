package com.example.model;

import io.micronaut.core.annotation.Introspected;
import io.micronaut.core.annotation.Nullable;
import java.util.List;
import javax.annotation.processing.Generated;

/**
 * A country that a hand-written class wraps.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public interface Country {
    String getId();

    String getName();

    String getAlpha2();

    boolean getActive();

    @Nullable String getNickname();

    List<String> getTags();
}
