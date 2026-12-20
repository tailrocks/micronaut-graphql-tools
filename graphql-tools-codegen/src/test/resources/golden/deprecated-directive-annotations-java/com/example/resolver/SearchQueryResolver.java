package com.example.resolver;

import com.example.model.SearchFilter;
import com.example.model.State;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.search.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface SearchQueryResolver extends QueryResolver {
    @Nullable State search(@Nullable SearchFilter filter);
}
