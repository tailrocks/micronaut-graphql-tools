package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Item.class)
public class ItemResolver {
    public String name(Item item) {
        return "resolved";
    }
}
