package example;

import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;

@GraphQLClient(schema = "books")
public interface BookClient {

    @GraphQLOperation("{ book(id: 1) }")
    Object first();

    @GraphQLOperation("{ book(id: 2) }")
    Object second();

}
