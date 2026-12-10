package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
data class NovelModel(override val title: String = "title") : BookGraph
