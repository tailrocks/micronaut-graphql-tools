package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

@Singleton
@GraphQLRootResolver
public class Query {

    public CompletionStage<String> later() {
        return CompletableFuture.failedFuture(new NotFoundException(9));
    }

    public CompletionStage<String> laterRuntime() {
        return CompletableFuture.failedFuture(new IllegalStateException("secret later"));
    }

}
