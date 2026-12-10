package example;

import graphql.schema.DataFetchingEnvironment;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(BookListBlock.class)
public class BookListBlockResolver {
    public String subtitle(BookListBlock block, DataFetchingEnvironment env) {
        return "localContext=" + env.getLocalContext();
    }
}
