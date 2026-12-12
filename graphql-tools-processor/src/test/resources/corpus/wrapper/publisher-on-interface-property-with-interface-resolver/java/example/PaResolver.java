package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;

@Singleton
@GraphQLTypeResolver(PA.class)
public class PaResolver {

    @GraphQLSchemaCoordinate("PA.x")
    public String x(PA pa) {
        return "x";
    }

}
