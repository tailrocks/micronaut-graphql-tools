package com.example.resolver;

import graphql.schema.DataFetchingEnvironment;
import io.micronaut.graphql.tools.resolver.SubscriptionResolver;
import javax.annotation.processing.Generated;
import org.reactivestreams.Publisher;

/**
 * The resolver contract of the field Subscription.ticks.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface TicksSubscriptionResolver extends SubscriptionResolver {
    Publisher<Integer> ticks(DataFetchingEnvironment environment);
}
