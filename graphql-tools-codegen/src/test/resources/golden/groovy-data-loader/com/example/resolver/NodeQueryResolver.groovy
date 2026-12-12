package com.example.resolver;

import com.example.model.Node;
import graphql.schema.DataFetchingEnvironment;
import groovy.transform.CompileStatic;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;

/**
 * The resolver contract of the field Query.node.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@CompileStatic
public interface NodeQueryResolver extends QueryResolver {
    @Nullable Node node(String id, DataFetchingEnvironment environment);
}
