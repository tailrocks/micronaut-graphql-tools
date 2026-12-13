package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Book.class)
public class BookSummaryResolver {

    @GraphQLSchemaCoordinate("Book.summary")
    public String summary(Book book) {
        return "Book " + book.getTitle();
    }

}
