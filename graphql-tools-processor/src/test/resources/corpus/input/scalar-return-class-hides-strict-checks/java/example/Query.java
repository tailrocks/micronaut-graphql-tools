package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;

@Singleton
@GraphQLRootResolver
public class Query {

    public Integer search(Filter filter) {
        return 1;
    }

    public String stray() {
        return "";
    }

}
