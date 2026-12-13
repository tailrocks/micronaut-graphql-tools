package example;

import java.math.BigDecimal;
import java.math.BigInteger;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(ExtendedFields.class)
public class ExtendedFieldsResolver {

    public long testLong1(ExtendedFields source) {
        return Long.MAX_VALUE;
    }

    public Long testLong2(ExtendedFields source) {
        return Long.MIN_VALUE;
    }

    public short testShort1(ExtendedFields source) {
        return Short.MAX_VALUE;
    }

    public Short testShort2(ExtendedFields source) {
        return Short.MIN_VALUE;
    }

    public BigDecimal testBigDecimal(ExtendedFields source) {
        return BigDecimal.ZERO;
    }

    public BigInteger testBigInteger(ExtendedFields source) {
        return BigInteger.ONE;
    }

}
