package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {
    public ShelfPayload shelfPayload() {
        return new ShelfPayload();
    }

    public AuthorError authorError(boolean access) {
        return null;
    }
}
