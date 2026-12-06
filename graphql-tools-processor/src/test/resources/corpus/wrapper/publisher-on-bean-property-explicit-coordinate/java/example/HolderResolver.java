package example;

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Holder.class)
public class HolderResolver {

    @GraphQLSchemaCoordinate("Holder.name")
    public String label(Holder holder) {
        return "resolved";
    }

}
