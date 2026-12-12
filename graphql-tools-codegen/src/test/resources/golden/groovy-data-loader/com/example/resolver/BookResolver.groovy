package com.example.resolver;

import com.example.model.Book;
import com.example.model.Review;
import graphql.schema.DataFetchingEnvironment;
import groovy.transform.CompileStatic;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.resolver.TypeResolver;
import java.util.List;
import javax.annotation.processing.Generated;
import org.dataloader.DataLoader;

/**
 * The resolver contract of the type Book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@CompileStatic
public interface BookResolver extends TypeResolver<Book> {
    List<Review> reviews(Book source, @Nullable Integer first, DataLoader<Long, Review> reviewLoader, DataFetchingEnvironment environment);

    @Nullable List<@Nullable Book> related(Book source, @Nullable Integer first, DataFetchingEnvironment environment);
}
