package example;

import graphql.execution.DataFetcherResult;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

@Singleton
@GraphQLRootResolver
public class Query {

    public DataFetcherResult<Item> item() {
        return DataFetcherResult.<Item>newResult().data(new Item("first")).localContext("context-field").build();
    }

    public CompletionStage<DataFetcherResult<Item>> asyncItem() {
        return CompletableFuture.completedFuture(
                DataFetcherResult.<Item>newResult().data(new Item("async")).localContext("context-async").build());
    }

    public List<DataFetcherResult<Item>> items() {
        return List.of(
                DataFetcherResult.<Item>newResult().data(new Item("a")).localContext("context-a").build(),
                DataFetcherResult.<Item>newResult().data(new Item("b")).localContext("context-b").build());
    }

}
