package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class KeyedQuery {

    public Book book() {
        return new Book("Dune");
    }

    public Book novel() {
        return new Book("Emma");
    }

}
