package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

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
