package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;

@GraphQLRootResolver
public abstract class AbstractRootResolver {

    public abstract String hello();

}
