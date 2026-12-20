package com.example.resolver;

import com.example.model.Item;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import java.util.UUID;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.item.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface ItemQueryResolver extends QueryResolver {
    @Nullable Item item(UUID key);
}
