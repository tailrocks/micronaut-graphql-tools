package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(name = "MediaSection")
data class MediaSection(override val title: String = "media") : Section
