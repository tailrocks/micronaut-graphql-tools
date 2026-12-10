package com.example.resolver;

import com.example.model.Doc;
import com.example.model.Filter;
import com.example.model.Lookup;
import com.example.model.Pick;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import java.util.List;
import javax.annotation.processing.Generated;

/**
 * The resolver contract of the field Query.search.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface SearchQueryResolver extends QueryResolver {
    @Nullable List<@Nullable Doc> search(@Nullable Lookup lookup, @Nullable Pick pick, @Nullable Filter filter);
}
