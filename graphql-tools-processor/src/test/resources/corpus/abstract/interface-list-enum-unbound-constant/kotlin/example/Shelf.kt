package example

import graphql.execution.DataFetcherResult
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(name = "Shelf")
class Shelf {

    val blocks: List<DataFetcherResult<Block>> = listOf(
        DataFetcherResult.newResult<Block>().data(BookListBlock()).build(),
        DataFetcherResult.newResult<Block>().data(BannerBlock()).build(),
    )

}
