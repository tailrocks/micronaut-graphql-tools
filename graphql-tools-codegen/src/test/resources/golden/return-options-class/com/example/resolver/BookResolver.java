package com.example.resolver;

import com.example.model.Book;
import com.example.model.Review;
import io.micronaut.graphql.tools.resolver.TypeResolver;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Mono;

/**
 * The resolver contract of the type Book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface BookResolver extends TypeResolver<Book> {
    Mono<List<Review>> reviews(Book source, @Nullable Integer first);

    Mono<@Nullable List<@Nullable String>> editors(Book source, @Nullable Integer first);

    Mono<@Nullable Integer> rating(Book source, int scale);
}
