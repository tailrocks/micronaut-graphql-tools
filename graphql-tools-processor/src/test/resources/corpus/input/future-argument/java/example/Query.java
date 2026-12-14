package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;

import java.util.concurrent.Future;

@Singleton
@GraphQLRootResolver
public class Query {

    public String describe(Future<Filter> filter) {
        return null;
    }

}
