package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class NoteModel implements TextGraph {
    String body
}
