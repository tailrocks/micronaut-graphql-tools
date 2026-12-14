package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;

@Singleton
@GraphQLRootResolver
public class Query {

    public String search(Filter filter) {
        return filter.getText();
    }

    public String stray(String value) {
        return value;
    }

}
