package example

import groovy.transform.CompileStatic
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import jakarta.inject.Singleton

@CompileStatic
@Factory
class Dictionary {
    @Bean
    @Singleton
    GraphQLSchemaMappingDictionaryCustomizer members() {
        return { dictionary ->
            dictionary.registerType('OrdM1', OrdM1).registerType('OrdM3', OrdM3).registerType('OrdN1', OrdN1).registerType('OrdN3', OrdN3)
        } as GraphQLSchemaMappingDictionaryCustomizer
    }
}
