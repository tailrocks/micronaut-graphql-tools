package example;

import graphql.Scalars;
import graphql.schema.GraphQLScalarType;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.WiringFactory;
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer;
import jakarta.inject.Singleton;

@Singleton
public class ReplaceFetcher implements GraphQLRuntimeWiringCustomizer {

    @Override
    public void customize(RuntimeWiring.Builder builder) {
        builder.type("Query", type -> type.dataFetcher("hello", environment -> "replaced"));
        builder.type("Item", type -> type.defaultDataFetcher(environment -> "replaced"));
        builder.wiringFactory(new WiringFactory() {
        });
        builder.scalar(GraphQLScalarType.newScalar()
                .name("Long")
                .coercing(Scalars.GraphQLInt.getCoercing())
                .build());
        builder.type("Payload", type -> type.typeResolver(environment -> null));
    }

}
