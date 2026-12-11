package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {
    public String label() {
        return "label";
    }

    @Override
    public String toString() {
        return "Query";
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Query;
    }

    @Override
    public int hashCode() {
        return 1;
    }
}
