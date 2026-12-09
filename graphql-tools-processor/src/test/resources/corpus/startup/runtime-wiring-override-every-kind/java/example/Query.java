package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public String hello() {
        return "hello";
    }

    public Item item() {
        return new Item();
    }

    public Payload payload() {
        return new Item();
    }

    public Long amount() {
        return 42L;
    }

}
