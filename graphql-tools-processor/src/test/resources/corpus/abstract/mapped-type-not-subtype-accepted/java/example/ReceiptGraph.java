package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public interface ReceiptGraph {
    String getCode();
}
