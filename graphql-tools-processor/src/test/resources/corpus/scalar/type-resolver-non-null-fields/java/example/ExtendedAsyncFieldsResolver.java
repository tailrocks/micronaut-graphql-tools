package example;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(ExtendedAsyncFields.class)
public class ExtendedAsyncFieldsResolver {

    public CompletionStage<Long> testLong(ExtendedAsyncFields source) {
        return CompletableFuture.completedFuture(Long.MIN_VALUE);
    }

    public CompletionStage<Short> testShort(ExtendedAsyncFields source) {
        return CompletableFuture.completedFuture(Short.MIN_VALUE);
    }

    public CompletionStage<BigDecimal> testBigDecimal(ExtendedAsyncFields source) {
        return CompletableFuture.completedFuture(BigDecimal.ZERO);
    }

    public CompletionStage<BigInteger> testBigInteger(ExtendedAsyncFields source) {
        return CompletableFuture.completedFuture(BigInteger.ONE);
    }

}
