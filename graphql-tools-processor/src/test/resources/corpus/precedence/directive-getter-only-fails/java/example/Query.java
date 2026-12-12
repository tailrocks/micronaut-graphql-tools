package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {

    public List<Item> items() {
        return List.of(new Item("pen", 1L), new Item("ink", 1L));
    }

}
