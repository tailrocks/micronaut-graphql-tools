package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {
    public List<Section> sections() {
        return List.of(new TextSection("notes"));
    }

    public Node node(String id) {
        return new TextSection(id);
    }
}
