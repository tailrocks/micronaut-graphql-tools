package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate;

@GraphQLTypeResolver(BookWithAuthor.class)
public interface BookWithAuthorContract {

    @GraphQLSchemaCoordinate("Book.summary")
    String summary(BookWithAuthor book);

}
