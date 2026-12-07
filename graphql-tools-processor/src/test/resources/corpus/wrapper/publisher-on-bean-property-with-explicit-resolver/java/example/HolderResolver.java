package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;

@Singleton
@GraphQLTypeResolver(Holder.class)
public class HolderResolver {

    @GraphQLSchemaCoordinate("Holder.name")
    public String label(Holder holder) {
        return "name";
    }

}
