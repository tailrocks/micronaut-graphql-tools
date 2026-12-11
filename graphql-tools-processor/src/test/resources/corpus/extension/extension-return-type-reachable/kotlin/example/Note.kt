package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Note {
    val text: String = "text"
}
