package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Book.class)
public class OriginalBookResolver {

    public String summary(Book book) {
        return "original summary";
    }

}
