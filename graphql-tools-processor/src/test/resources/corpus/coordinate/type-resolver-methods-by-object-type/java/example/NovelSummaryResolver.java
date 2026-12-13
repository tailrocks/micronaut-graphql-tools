package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Book.class)
public class NovelSummaryResolver {

    @GraphQLSchemaCoordinate("Novel.summary")
    public String summary(Book book) {
        return "Novel " + book.getTitle();
    }

}
