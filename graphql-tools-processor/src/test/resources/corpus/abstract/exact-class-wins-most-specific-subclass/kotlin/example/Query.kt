package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {
    fun texts(): List<TextGraph> = listOf(NoteModel("a"), LongNoteModel("b"), AnnotatedLongNoteModel("c"))
}
