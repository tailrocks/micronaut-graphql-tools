package example

import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import jakarta.inject.Singleton

@Factory
class Dictionary {
    @Bean
    @Singleton
    GraphQLSchemaMappingDictionaryCustomizer mappings() {
        return { dictionary ->
            dictionary
                    .registerType('Book', BookGraph)
                    .registerType('Novel', NovelModel)
        } as GraphQLSchemaMappingDictionaryCustomizer
    }
}
