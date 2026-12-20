package com.example.resolver;

import com.example.model.Doc;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.doc.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface DocQueryResolver extends QueryResolver {
    @Nullable Doc doc();
}
