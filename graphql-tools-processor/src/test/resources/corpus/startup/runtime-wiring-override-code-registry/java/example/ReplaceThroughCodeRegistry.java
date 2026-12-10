package example;

import graphql.schema.FieldCoordinates;
import graphql.schema.GraphQLCodeRegistry;
import graphql.schema.StaticDataFetcher;
import graphql.schema.idl.RuntimeWiring;
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer;
import jakarta.inject.Singleton;

@Singleton
public class ReplaceThroughCodeRegistry implements GraphQLRuntimeWiringCustomizer {

    @Override
    public void customize(RuntimeWiring.Builder builder) {
        builder.codeRegistry(GraphQLCodeRegistry.newCodeRegistry()
                .dataFetcher(FieldCoordinates.coordinates("Query", "hello"), new StaticDataFetcher("replaced"))
                .dataFetcher(FieldCoordinates.coordinates("Item", "name"), new StaticDataFetcher("replaced"))
                .typeResolver("Payload", environment -> null));
    }

}
