package example;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(StandardAsyncFields.class)
public class StandardAsyncFieldsResolver {

    public CompletionStage<String> testString(StandardAsyncFields source) {
        return CompletableFuture.completedFuture("test");
    }

    public CompletionStage<Boolean> testBoolean(StandardAsyncFields source) {
        return CompletableFuture.completedFuture(Boolean.FALSE);
    }

    public CompletionStage<Integer> testInt(StandardAsyncFields source) {
        return CompletableFuture.completedFuture(Integer.valueOf(Integer.MIN_VALUE));
    }

    public CompletionStage<Float> testFloat(StandardAsyncFields source) {
        return CompletableFuture.completedFuture(Float.valueOf(Float.MIN_VALUE));
    }

    public CompletionStage<String> testID(StandardAsyncFields source) {
        return CompletableFuture.completedFuture("id");
    }

}
