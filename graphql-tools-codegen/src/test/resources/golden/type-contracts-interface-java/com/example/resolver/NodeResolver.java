package com.example.resolver;

import com.example.model.Node;
import io.micronaut.graphql.tools.resolver.TypeResolver;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the type Node.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface NodeResolver extends TypeResolver<Node> {
    @Nullable String label(Node source, @Nullable String language);
}
