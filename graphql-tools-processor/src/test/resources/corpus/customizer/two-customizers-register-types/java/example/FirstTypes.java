package example;

import io.micronaut.core.annotation.Order;
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer;
import io.micronaut.graphql.tools.mapping.SchemaMappingDictionary;
import jakarta.inject.Singleton;

@Singleton
@Order(1)
public class FirstTypes implements GraphQLSchemaMappingDictionaryCustomizer {

    @Override
    public void customize(SchemaMappingDictionary dictionary) {
        dictionary.registerType("First", First.class);
    }

}
