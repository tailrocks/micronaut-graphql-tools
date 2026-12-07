package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(BookGraph::class)
data class BookModel(override val title: String = "title") : BookGraph
