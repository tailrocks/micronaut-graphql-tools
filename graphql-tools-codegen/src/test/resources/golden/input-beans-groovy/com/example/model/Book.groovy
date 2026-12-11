package com.example.model;

import groovy.transform.Canonical;
import groovy.transform.CompileStatic;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.core.annotation.Nullable;
import javax.annotation.processing.Generated;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
@Canonical
@CompileStatic
public final class Book {
    final String id;

    final String title;

    final @Nullable Integer rating;
}
