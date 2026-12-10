package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.Optional;

@Singleton
@GraphQLRootResolver
public class Query {

    public List<Optional<String>> names() {
        return List.of();
    }

}
