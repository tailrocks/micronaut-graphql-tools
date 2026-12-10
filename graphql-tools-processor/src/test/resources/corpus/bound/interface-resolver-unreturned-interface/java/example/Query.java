package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public Pen pen() {
        return new Pen();
    }

    public Cup cup() {
        return new Cup();
    }

}
