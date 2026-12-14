package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;
import java.math.BigDecimal;
import java.math.BigInteger;

@GraphQLType
public class RequiredTest {

    public long getTestLong1() {
        return Long.MAX_VALUE;
    }

    public Long getTestLong2() {
        return Long.MIN_VALUE;
    }

    public short getTestShort1() {
        return Short.MAX_VALUE;
    }

    public Short getTestShort2() {
        return Short.MIN_VALUE;
    }

    public BigDecimal getTestBigDecimal() {
        return BigDecimal.ZERO;
    }

    public BigInteger getTestBigInteger() {
        return BigInteger.ONE;
    }

}
