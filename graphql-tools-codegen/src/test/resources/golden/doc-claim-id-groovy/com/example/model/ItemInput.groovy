package com.example.model;

import groovy.transform.Canonical;
import groovy.transform.CompileStatic;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.core.annotation.Nullable;
import java.util.List;
import java.util.UUID;
import javax.annotation.processing.Generated;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
@Canonical
@CompileStatic
public final class ItemInput {
    UUID key;

    @Nullable List<UUID> others;
}
