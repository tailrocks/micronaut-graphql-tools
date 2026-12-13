package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;

@Singleton
@GraphQLRootResolver
public class Query {

    public java.util.concurrent.CompletionStage<java.util.concurrent.CompletionStage<Book>> book(String id) {
        return null;
    }

}
