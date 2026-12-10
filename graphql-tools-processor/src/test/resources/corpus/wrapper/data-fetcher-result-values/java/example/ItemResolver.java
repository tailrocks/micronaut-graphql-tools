package example;

import graphql.schema.DataFetchingEnvironment;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Item.class)
public class ItemResolver {

    public String label(Item item, DataFetchingEnvironment env) {
        return item.getName() + "@" + env.getLocalContext();
    }

}
