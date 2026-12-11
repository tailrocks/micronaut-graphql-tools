package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {
    @GraphQLSchemaCoordinate("Query.label")
    public String label() {
        return format("label");
    }

    public String format(String value) {
        return value;
    }
}
