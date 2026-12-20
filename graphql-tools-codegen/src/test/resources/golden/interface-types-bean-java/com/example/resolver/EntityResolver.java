package com.example.resolver;

import com.example.model.Entity;
import io.micronaut.graphql.tools.resolver.TypeResolver;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the type Entity.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface EntityResolver extends TypeResolver<Entity> {
    /**
     * Has an argument, so a type contract resolves it.
     */
    List<Entity> related(Entity source, @Nullable Integer first);
}
