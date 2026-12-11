package example

import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import jakarta.inject.Singleton

@Factory
class Dictionary {
    @Bean
    @Singleton
    fun members(): GraphQLSchemaMappingDictionaryCustomizer =
        GraphQLSchemaMappingDictionaryCustomizer { dictionary ->
            dictionary.registerType("OrdM1", OrdM1::class.java).registerType("OrdM3", OrdM3::class.java)
                .registerType("OrdN1", OrdN1::class.java).registerType("OrdN3", OrdN3::class.java)
        }
}
