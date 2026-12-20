package com.example.resolver;

import com.example.Legacy;
import com.example.model.State;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.old.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface OldQueryResolver extends QueryResolver {
    /**
     * @deprecated Use current. *&#47; &amp;
     */
    @Deprecated
    @Legacy("Use current. */ &")
    @Nullable State old(@Legacy("No longer supported") @Nullable String value);
}
