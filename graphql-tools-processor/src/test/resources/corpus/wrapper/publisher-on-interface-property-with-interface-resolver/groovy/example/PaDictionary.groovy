package example

import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import jakarta.inject.Singleton

@Factory
class PaDictionary {

    @Bean
    @Singleton
    GraphQLSchemaMappingDictionaryCustomizer paTypes() {
        return { dictionary -> dictionary.registerType('PA', PA) } as GraphQLSchemaMappingDictionaryCustomizer
    }

}
