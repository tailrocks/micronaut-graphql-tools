package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
open class LongNoteModel(body: String) : NoteModel(body)
