package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {
    List<TextGraph> texts() {
        return [new NoteModel(body: 'a'), new LongNoteModel(body: 'b'), new AnnotatedLongNoteModel(body: 'c')]
    }
}
