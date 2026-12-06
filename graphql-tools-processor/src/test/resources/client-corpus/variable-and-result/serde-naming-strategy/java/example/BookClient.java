package example;

import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;

@GraphQLClient(schema = "books")
public interface BookClient {

    @GraphQLOperation("query { book { book_title } }")
    Book book();

    @GraphQLOperation("mutation Save($input: BookInput!) { save(input: $input) }")
    Boolean save(Book input);
}
