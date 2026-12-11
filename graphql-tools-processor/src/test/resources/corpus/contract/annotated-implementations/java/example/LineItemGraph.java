package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public interface LineItemGraph {

    String getName();

    int getAmount();

}
