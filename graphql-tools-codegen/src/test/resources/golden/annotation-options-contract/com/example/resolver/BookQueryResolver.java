package com.example.resolver;

import com.example.Audited;
import com.example.Limit;
import com.example.model.Book;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Audited
@Limit(
        max = 10,
        names = {"a", "b"}
)
public interface BookQueryResolver extends QueryResolver {
    @Nullable Book book(String id);
}
