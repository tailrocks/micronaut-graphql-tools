package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLIgnore;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;

@Singleton
@GraphQLRootResolver
public class Query {

    public Item item() {
        return new Item();
    }

    public Level level() {
        return Level.HIGH;
    }

    public String describe(Filter filter) {
        return filter.getText();
    }

    @GraphQLIgnore
    public String helper(String value) {
        return value;
    }

}
