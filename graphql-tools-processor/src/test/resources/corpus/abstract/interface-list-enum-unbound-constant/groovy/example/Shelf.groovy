package example

import graphql.execution.DataFetcherResult
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(name = 'Shelf')
class Shelf {

    List<DataFetcherResult<Block>> getBlocks() {
        return [
                DataFetcherResult.<Block>newResult().data(new BookListBlock()).build(),
                DataFetcherResult.<Block>newResult().data(new BannerBlock()).build()
        ]
    }

}
