package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import java.math.BigDecimal;
import java.math.BigInteger;

@GraphQLType
public class Test {

    @GraphQLField
    public String hello(long testLong1, Long testLong2, short testShort1, Short testShort2, BigDecimal testBigDecimal, BigInteger testBigInteger) {
        return "testLong1=" + testLong1 + " " + "testLong2=" + testLong2 + " " + "testShort1=" + testShort1 + " " + "testShort2=" + testShort2 + " " + "testBigDecimal=" + testBigDecimal + " " + "testBigInteger=" + testBigInteger;
    }

}
