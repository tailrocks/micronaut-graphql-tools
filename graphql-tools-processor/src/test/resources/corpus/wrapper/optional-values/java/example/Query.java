package example;

import graphql.execution.DataFetcherResult;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

@Singleton
@GraphQLRootResolver
public class Query {

    public Optional<String> present() {
        return Optional.of("here");
    }

    public Optional<String> absent() {
        return Optional.empty();
    }

    public CompletionStage<Optional<Item>> asyncItem() {
        return CompletableFuture.completedFuture(Optional.of(new Item()));
    }

    public DataFetcherResult<Optional<String>> wrapped() {
        return DataFetcherResult.<Optional<String>>newResult().data(Optional.of("wrapped")).build();
    }

    public List<Optional<String>> names() {
        return List.of(Optional.of("a"), Optional.empty(), Optional.of("c"));
    }

}
