package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(BookGraph)
class BookModel implements BookGraph {
    String getTitle() { 'title' }
}
