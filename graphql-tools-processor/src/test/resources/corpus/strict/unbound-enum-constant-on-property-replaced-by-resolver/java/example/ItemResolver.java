package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Item.class)
public class ItemResolver {

    public Kind kind(Item item) {
        return Kind.FICTION;
    }

}
