package example;

import graphql.schema.FieldCoordinates;
import graphql.schema.StaticDataFetcher;
import graphql.schema.idl.RuntimeWiring;
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer;
import jakarta.inject.Singleton;
import java.util.Set;

@Singleton
public class KindClaim implements GraphQLRuntimeWiringCustomizer {

    @Override
    public Set<FieldCoordinates> getClaimedFields() {
        return Set.of(FieldCoordinates.coordinates("Item", "kind"));
    }

    @Override
    public void customize(RuntimeWiring.Builder builder) {
        builder.type("Item", type -> type.dataFetcher("kind", new StaticDataFetcher("FICTION")));
    }

}
