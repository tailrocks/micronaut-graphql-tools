package com.example.resolver;

import com.example.model.Book;
import com.example.model.BookInput;
import graphql.schema.DataFetchingEnvironment;
import groovy.transform.CompileStatic;
import io.micronaut.graphql.tools.resolver.MutationResolver;
import javax.annotation.processing.Generated;

/**
 * The resolver contract of the field Mutation.addBook.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@CompileStatic
public interface AddBookMutationResolver extends MutationResolver {
    Book addBook(BookInput input, DataFetchingEnvironment environment);
}
