package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {
    public List<Section> sections() {
        return List.of(new TextSection(), new MediaSection());
    }

    public TextSection text() {
        return new TextSection();
    }
}
