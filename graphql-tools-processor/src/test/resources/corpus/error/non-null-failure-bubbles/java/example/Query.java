package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public String ok() {
        return "fine";
    }

    public String boomNonNull() {
        throw new IllegalStateException("secret detail");
    }

}
