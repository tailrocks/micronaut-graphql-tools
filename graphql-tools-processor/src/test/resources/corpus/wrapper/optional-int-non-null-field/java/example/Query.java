package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.OptionalInt;

@Singleton
@GraphQLRootResolver
public class Query {

    public OptionalInt count() {
        return OptionalInt.of(1);
    }

}
