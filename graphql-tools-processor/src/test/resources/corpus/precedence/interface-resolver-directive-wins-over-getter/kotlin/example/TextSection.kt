package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(name = "TextSection")
data class TextSection(
    override val title: String = "text",
    val summary: String = "own",
) : Section
