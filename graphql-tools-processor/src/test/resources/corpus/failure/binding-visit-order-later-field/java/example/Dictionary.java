package example;

import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer;
import jakarta.inject.Singleton;

@Factory
public class Dictionary {

    @Bean
    @Singleton
    GraphQLSchemaMappingDictionaryCustomizer members() {
        return dictionary -> dictionary
                .registerType("OrdM1", OrdM1.class)
                .registerType("OrdM3", OrdM3.class)
                .registerType("OrdN1", OrdN1.class)
                .registerType("OrdN3", OrdN3.class);
    }

}
