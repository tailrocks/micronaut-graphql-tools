package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

import java.util.List;

@Singleton
@GraphQLTypeResolver(Shop.class)
public class ShopResolver {

    public String order(Shop shop, List<ResolverItem> items) {
        return null;
    }

}
