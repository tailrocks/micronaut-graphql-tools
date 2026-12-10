package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.Optional;

@Singleton
@GraphQLRootResolver
public class Query {

    public Optional<Boolean> count() {
        return Optional.of(true);
    }

}
