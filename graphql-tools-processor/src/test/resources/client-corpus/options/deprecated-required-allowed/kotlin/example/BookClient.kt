package example

import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

@GraphQLClient(schema = "books")
interface BookClient {

    @GraphQLOperation("{ book(id: 1) }")
    fun first(): Any?

    @GraphQLOperation("{ book(id: 2) }")
    fun second(): Any?

}
