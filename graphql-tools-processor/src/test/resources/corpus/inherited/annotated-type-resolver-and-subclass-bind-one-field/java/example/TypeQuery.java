package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class TypeQuery {

    public Book book(String id) {
        return new Book(id, "Title " + id);
    }

}
