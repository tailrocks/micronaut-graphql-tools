package com.example.resolver;

import com.example.model.Country;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.resolver.TypeResolver;
import java.util.List;
import javax.annotation.processing.Generated;

/**
 * The resolver contract of the type Country.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface CountryResolver extends TypeResolver<Country> {
    /**
     * Has an argument, so a type contract resolves it.
     */
    List<Country> neighbours(Country source, @Nullable Integer first);
}
