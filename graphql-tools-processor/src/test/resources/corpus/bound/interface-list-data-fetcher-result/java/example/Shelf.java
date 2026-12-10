package example;

import graphql.execution.DataFetcherResult;
import io.micronaut.graphql.tools.annotation.GraphQLType;

import java.util.List;

@GraphQLType(name = "Shelf")
public class Shelf {
    public List<DataFetcherResult<Block>> getBlocks() {
        return List.of(
                DataFetcherResult.<Block>newResult().data(new BookListBlock()).localContext("from-bestsellers").build(),
                DataFetcherResult.<Block>newResult().data(new BannerBlock()).build());
    }

    public boolean isHasNext() {
        return false;
    }
}
