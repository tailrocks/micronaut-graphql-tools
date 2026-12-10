package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {

    public TextSection text() {
        return new TextSection();
    }

    public List<Section> sections() {
        return List.of(new TextSection(), new MediaSection());
    }

}
