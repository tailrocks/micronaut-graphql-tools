package com.example.resolver;

import com.example.model.Book;
import io.micronaut.graphql.tools.resolver.SubscriptionResolver;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;

/**
 * The resolver contract of the root type Subscription.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface SubscriptionContract extends SubscriptionResolver {
    Publisher<Book> bookAdded(@Nullable String genre);

    Publisher<Book> book(String id);

    Publisher<List<@Nullable Integer>> ticks();
}
