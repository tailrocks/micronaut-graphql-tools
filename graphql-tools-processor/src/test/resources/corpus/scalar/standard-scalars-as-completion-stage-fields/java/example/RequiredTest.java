package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

@GraphQLType
public class RequiredTest {

    public CompletionStage<String> getTestString() {
        return CompletableFuture.completedFuture("test");
    }

    public CompletionStage<Boolean> getTestBoolean() {
        return CompletableFuture.completedFuture(Boolean.FALSE);
    }

    public CompletionStage<Integer> getTestInt() {
        return CompletableFuture.completedFuture(Integer.valueOf(Integer.MIN_VALUE));
    }

    public CompletionStage<Float> getTestFloat() {
        return CompletableFuture.completedFuture(Float.valueOf(Float.MIN_VALUE));
    }

    public CompletionStage<String> getTestID() {
        return CompletableFuture.completedFuture("id");
    }

}
