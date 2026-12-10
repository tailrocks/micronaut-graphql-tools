package example;

import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer;
import jakarta.inject.Singleton;

@Factory
public class NoteDictionary {

    @Bean
    @Singleton
    GraphQLSchemaMappingDictionaryCustomizer members() {
        return dictionary -> dictionary
                .registerType("Plain", PlainNote.class)
                .registerType("Long", LongNote.class);
    }

}
