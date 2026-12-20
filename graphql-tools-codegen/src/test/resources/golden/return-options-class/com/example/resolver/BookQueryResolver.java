package com.example.resolver;

import com.example.model.Book;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Mono;

/**
 * The resolver contract of the field Query.book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface BookQueryResolver extends QueryResolver {
    Mono<@Nullable Book> book(String id);
}
