package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.input.ArgumentValue;
import java.util.concurrent.CompletionStage;

@Singleton
@GraphQLRootResolver
public class Query {

    public String omitted(ArgumentValue<CompletionStage<Filter>> a, String b) {
        return b;
    }

}
