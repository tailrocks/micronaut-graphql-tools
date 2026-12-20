package com.example.resolver;

import com.example.model.Item;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import java.util.List;
import javax.annotation.processing.Generated;

/**
 * The resolver contract of the field Query.items.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface ItemsQueryResolver extends QueryResolver {
    List<Item> items();
}
