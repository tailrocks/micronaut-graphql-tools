package example;

import example.model.Book;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;
import io.micronaut.serde.annotation.SerdeImport;

@GraphQLClient(schema = "books")
@SerdeImport(packageName = "example.model", mixin = SerdeModels.Book.class)
public interface BookClient {

    @GraphQLOperation("query { book { book_title } }")
    Book book();

    @GraphQLOperation("mutation Save($input: BookInput!) { save(input: $input) }")
    Boolean save(Book input);
}
