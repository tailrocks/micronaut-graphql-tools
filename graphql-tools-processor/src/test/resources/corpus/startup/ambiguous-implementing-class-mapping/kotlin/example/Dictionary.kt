package example

import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import jakarta.inject.Singleton

@Factory
class Dictionary {
    @Bean
    @Singleton
    fun mappings(): GraphQLSchemaMappingDictionaryCustomizer = GraphQLSchemaMappingDictionaryCustomizer { dictionary ->
        dictionary.registerType("Book", BookGraph::class.java).registerType("Novel", NovelModel::class.java)
    }
}
