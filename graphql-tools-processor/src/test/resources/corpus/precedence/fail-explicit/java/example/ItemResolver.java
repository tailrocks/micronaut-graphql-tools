package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

@Singleton
@GraphQLTypeResolver(Item.class)
public class ItemResolver {

    public CompletionStage<Long> price(Item item) {
        return CompletableFuture.completedFuture(3L);
    }

}
