package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {
    public String title() {
        return "title";
    }

    public Note note() {
        return new Note();
    }
}
