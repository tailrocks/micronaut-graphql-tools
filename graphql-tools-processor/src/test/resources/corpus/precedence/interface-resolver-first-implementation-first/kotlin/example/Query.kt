package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {
    fun text(): TextSection = TextSection()

    fun sections(): List<Section> = listOf(TextSection(), MediaSection())
}
