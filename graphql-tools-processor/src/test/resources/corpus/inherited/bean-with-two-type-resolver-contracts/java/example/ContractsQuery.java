package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class ContractsQuery {

    public Novel book() {
        return new Novel("T", new Writer("N"));
    }

}
