package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class AnnotatedQuery {

    public String book(String id) {
        return "Title " + id;
    }

}
