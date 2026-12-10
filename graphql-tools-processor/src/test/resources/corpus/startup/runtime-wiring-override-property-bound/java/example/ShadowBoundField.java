package example;

import graphql.schema.StaticDataFetcher;
import graphql.schema.idl.RuntimeWiring;
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer;
import jakarta.inject.Singleton;

@Singleton
public class ShadowBoundField implements GraphQLRuntimeWiringCustomizer {

    @Override
    public void customize(RuntimeWiring.Builder builder) {
        builder.type("Item", type -> type.dataFetcher("name", new StaticDataFetcher("HIJACKED")));
    }

}
