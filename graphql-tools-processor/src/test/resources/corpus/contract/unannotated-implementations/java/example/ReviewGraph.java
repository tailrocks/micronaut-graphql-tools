package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public interface ReviewGraph {

    String getText();

    int getRating();

}
