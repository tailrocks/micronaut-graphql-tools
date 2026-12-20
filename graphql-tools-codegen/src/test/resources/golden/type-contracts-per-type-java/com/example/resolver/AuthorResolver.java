package com.example.resolver;

import com.example.model.Author;
import com.example.model.Book;
import io.micronaut.graphql.tools.resolver.TypeResolver;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the type Author.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface AuthorResolver extends TypeResolver<Author> {
    List<Book> books(Author source, @Nullable Integer first);
}
