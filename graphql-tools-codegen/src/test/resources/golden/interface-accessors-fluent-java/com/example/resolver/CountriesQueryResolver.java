package com.example.resolver;

import com.example.model.Country;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import java.util.List;
import javax.annotation.processing.Generated;

/**
 * The resolver contract of the field Query.countries.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface CountriesQueryResolver extends QueryResolver {
    List<Country> countries();
}
