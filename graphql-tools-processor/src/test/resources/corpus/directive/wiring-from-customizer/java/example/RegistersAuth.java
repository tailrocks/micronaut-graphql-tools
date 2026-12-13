package example;

import graphql.schema.idl.RuntimeWiring;
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer;
import jakarta.inject.Singleton;

@Singleton
public class RegistersAuth implements GraphQLRuntimeWiringCustomizer {

    public static class NoOp implements graphql.schema.idl.SchemaDirectiveWiring {
    }

    @Override
    public void customize(RuntimeWiring.Builder builder) {
        builder.directive("auth", new NoOp());
    }

}
