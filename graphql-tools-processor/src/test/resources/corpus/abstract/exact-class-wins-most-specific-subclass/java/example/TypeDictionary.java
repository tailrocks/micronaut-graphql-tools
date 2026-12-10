package example;

import io.micronaut.context.annotation.Factory;
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer;
import jakarta.inject.Singleton;

@Factory
public class TypeDictionary {

    @Singleton
    GraphQLSchemaMappingDictionaryCustomizer dictionary() {
        return dictionary -> dictionary.registerType("Note", NoteModel.class).registerType("LongNote", LongNoteModel.class);
    }

}
