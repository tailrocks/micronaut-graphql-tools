package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLIgnore;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;

@Singleton
@GraphQLRootResolver
public class Query {

    public String hello() {
        return "world";
    }

    @GraphQLIgnore
    public String helper(String value) {
        return value;
    }

    public String stray(String value) {
        return value;
    }

}
