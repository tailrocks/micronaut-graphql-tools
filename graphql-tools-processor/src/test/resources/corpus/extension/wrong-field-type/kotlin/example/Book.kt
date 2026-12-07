package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Book {
    val title: String = "title"
    val pages: Int = 120
}
