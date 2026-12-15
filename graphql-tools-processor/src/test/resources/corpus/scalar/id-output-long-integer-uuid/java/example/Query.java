package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public long rootId() {
        return 9007199254740993L;
    }

    public Entity entity() {
        return new Entity();
    }

}
