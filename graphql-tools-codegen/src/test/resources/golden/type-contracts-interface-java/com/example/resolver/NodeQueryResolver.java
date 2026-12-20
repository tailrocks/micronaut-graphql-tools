package com.example.resolver;

import com.example.model.Node;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.node.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface NodeQueryResolver extends QueryResolver {
    @Nullable Node node(String id);
}
