package com.example.resolver;

import com.example.model.Contact;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.contact.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface ContactQueryResolver extends QueryResolver {
    @Nullable String contact(@Nullable Contact input);
}
