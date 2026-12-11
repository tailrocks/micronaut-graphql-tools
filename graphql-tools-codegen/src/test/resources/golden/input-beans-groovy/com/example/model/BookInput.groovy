package com.example.model;

import groovy.transform.Canonical;
import groovy.transform.CompileStatic;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.input.ArgumentValue;
import java.util.List;
import javax.annotation.processing.Generated;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
@Canonical
@CompileStatic
public final class BookInput {
    @Nullable String id;

    String title;

    @Nullable List<String> tags;

    ArgumentValue<String> note;
}
