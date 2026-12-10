package example;

import graphql.schema.FieldCoordinates;
import graphql.schema.GraphQLCodeRegistry;
import graphql.schema.StaticDataFetcher;
import graphql.schema.idl.RuntimeWiring;
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer;
import jakarta.inject.Singleton;
import java.util.Set;

@Singleton
public class ClaimAndAddUnbound implements GraphQLRuntimeWiringCustomizer {

    @Override
    public Set<FieldCoordinates> getClaimedFields() {
        return Set.of(FieldCoordinates.coordinates("Item", "label"));
    }

    @Override
    public void customize(RuntimeWiring.Builder builder) {
        builder.type("Item", type -> type.dataFetcher("label", new StaticDataFetcher("claimed")));
        builder.codeRegistry(GraphQLCodeRegistry.newCodeRegistry()
                .dataFetcher(FieldCoordinates.coordinates("Orphan", "id"), new StaticDataFetcher("orphan")));
    }

}
