package com.example.resolver;

import graphql.schema.DataFetchingEnvironment;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.note.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface NoteQueryResolver extends QueryResolver {
    @Nullable String note(DataFetchingEnvironment environment);
}
