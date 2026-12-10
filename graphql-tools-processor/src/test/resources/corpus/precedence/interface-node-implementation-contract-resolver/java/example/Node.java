package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public interface Node {
    String getId();
}
