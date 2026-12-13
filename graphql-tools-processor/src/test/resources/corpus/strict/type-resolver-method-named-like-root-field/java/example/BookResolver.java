package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;

@Singleton
@GraphQLTypeResolver(Book.class)
public class BookResolver {

    public String ping(Book book) {
        return "";
    }

}
