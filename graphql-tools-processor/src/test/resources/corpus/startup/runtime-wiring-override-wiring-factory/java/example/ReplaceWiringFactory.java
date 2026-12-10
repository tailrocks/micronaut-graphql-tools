package example;

import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.WiringFactory;
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer;
import jakarta.inject.Singleton;

@Singleton
public class ReplaceWiringFactory implements GraphQLRuntimeWiringCustomizer {

    @Override
    public void customize(RuntimeWiring.Builder builder) {
        builder.wiringFactory(new WiringFactory() {
        });
    }

}
