package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.concurrent.CompletableFuture;

@Singleton
@GraphQLRootResolver
public class Query {

    public CompletableFuture<Integer> greeting() {
        return CompletableFuture.completedFuture(1);
    }

}
