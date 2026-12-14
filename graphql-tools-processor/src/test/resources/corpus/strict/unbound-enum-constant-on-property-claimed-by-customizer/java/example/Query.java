package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public Item item() {
        return new Item();
    }

    public Kind defaultKind() {
        return Kind.FICTION;
    }

}
