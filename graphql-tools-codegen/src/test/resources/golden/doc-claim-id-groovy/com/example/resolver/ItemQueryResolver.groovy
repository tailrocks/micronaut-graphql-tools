package com.example.resolver;

import com.example.model.Item;
import groovy.transform.CompileStatic;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import java.util.UUID;
import javax.annotation.processing.Generated;

/**
 * The resolver contract of the field Query.item.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@CompileStatic
public interface ItemQueryResolver extends QueryResolver {
    @Nullable Item item(UUID key);
}
