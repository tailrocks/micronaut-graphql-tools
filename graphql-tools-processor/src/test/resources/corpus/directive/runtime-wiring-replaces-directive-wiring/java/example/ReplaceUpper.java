package example;

import graphql.schema.idl.RuntimeWiring;
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer;
import jakarta.inject.Singleton;

@Singleton
public class ReplaceUpper implements GraphQLRuntimeWiringCustomizer {

    @Override
    public void customize(RuntimeWiring.Builder builder) {
        builder.directive("upper", new Directives.NoOp());
    }

}
