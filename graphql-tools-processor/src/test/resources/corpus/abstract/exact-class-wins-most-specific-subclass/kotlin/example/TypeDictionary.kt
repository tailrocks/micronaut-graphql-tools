package example

import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import jakarta.inject.Singleton

@Factory
class TypeDictionary {
    @Bean
    @Singleton
    fun dictionary(): GraphQLSchemaMappingDictionaryCustomizer =
        GraphQLSchemaMappingDictionaryCustomizer { dictionary -> dictionary.registerType("Note", NoteModel::class.java).registerType("LongNote", LongNoteModel::class.java) }
}
