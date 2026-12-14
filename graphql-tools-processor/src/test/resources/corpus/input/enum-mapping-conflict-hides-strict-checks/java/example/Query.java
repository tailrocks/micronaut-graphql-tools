package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;

@Singleton
@GraphQLRootResolver
public class Query {

    public String paint(Color color) {
        return "";
    }

    public Other tint() {
        return Other.RED;
    }

}
