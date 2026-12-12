package com.example.resolver;

import com.example.model.Book;
import graphql.schema.DataFetchingEnvironment;
import groovy.transform.CompileStatic;
import io.micronaut.graphql.tools.resolver.SubscriptionResolver;
import javax.annotation.processing.Generated;
import org.reactivestreams.Publisher;

/**
 * The resolver contract of the field Subscription.bookAdded.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@CompileStatic
public interface BookAddedSubscriptionResolver extends SubscriptionResolver {
    Publisher<Book> bookAdded(DataFetchingEnvironment environment);
}
