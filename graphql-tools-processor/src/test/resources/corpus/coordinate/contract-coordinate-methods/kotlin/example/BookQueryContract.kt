package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate

@GraphQLRootResolver
interface BookQueryContract {
    @GraphQLSchemaCoordinate("Query.book")
    fun book(id: String): Book
}
