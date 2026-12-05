package example

import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

@GraphQLClient(schema = "books")
interface BookClient {

    @GraphQLOperation("query { book { book_title } }")
    fun book(): Book

    @GraphQLOperation("mutation Save(\$input: BookInput!) { save(input: \$input) }")
    fun save(input: Book): Boolean
}
