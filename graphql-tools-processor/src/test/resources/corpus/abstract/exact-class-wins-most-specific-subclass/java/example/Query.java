package example;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {
    public List<TextGraph> texts() {
        NoteModel note = new NoteModel();
        note.setBody("a");
        LongNoteModel longNote = new LongNoteModel();
        longNote.setBody("b");
        AnnotatedLongNoteModel annotated = new AnnotatedLongNoteModel();
        annotated.setBody("c");
        return List.of(note, longNote, annotated);
    }
}
