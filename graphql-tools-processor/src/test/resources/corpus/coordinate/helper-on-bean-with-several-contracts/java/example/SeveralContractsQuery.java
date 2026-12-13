package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class SeveralContractsQuery {

    public BookWithAuthor book(String id) {
        return new BookWithAuthor(id, "Title " + id, new Author("Jane"));
    }

}
