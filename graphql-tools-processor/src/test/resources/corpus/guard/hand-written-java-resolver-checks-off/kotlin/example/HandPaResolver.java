package example;

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(HandPA.class)
public class HandPaResolver {

    @GraphQLSchemaCoordinate("HandPA.x")
    public Integer x(HandPA source) {
        return 2;
    }

}
