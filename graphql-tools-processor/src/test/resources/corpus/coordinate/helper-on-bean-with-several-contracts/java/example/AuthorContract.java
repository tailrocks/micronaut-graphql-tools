package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate;

@GraphQLTypeResolver(Author.class)
public interface AuthorContract {

    @GraphQLSchemaCoordinate("Author.bio")
    String bio(Author author);

}
