package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import java.util.concurrent.*;

@Singleton
@GraphQLRootResolver
public class Query {

    public String search(CompletionStage<Filter> filter) {
        return "";
    }

}
