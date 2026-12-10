package com.example.resolver;

import com.example.model.Doc;
import groovy.transform.CompileStatic;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;

/**
 * The resolver contract of the field Query.doc.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@CompileStatic
public interface DocQueryResolver extends QueryResolver {
    @Nullable Doc doc();
}
