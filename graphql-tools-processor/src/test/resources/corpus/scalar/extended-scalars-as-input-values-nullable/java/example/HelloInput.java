package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;
import java.math.BigDecimal;
import java.math.BigInteger;

@GraphQLInput
public class HelloInput {

    private long testLong1;
    private Long testLong2;
    private short testShort1;
    private Short testShort2;
    private BigDecimal testBigDecimal;
    private BigInteger testBigInteger;

    public long getTestLong1() {
        return testLong1;
    }

    public void setTestLong1(long testLong1) {
        this.testLong1 = testLong1;
    }

    public Long getTestLong2() {
        return testLong2;
    }

    public void setTestLong2(Long testLong2) {
        this.testLong2 = testLong2;
    }

    public short getTestShort1() {
        return testShort1;
    }

    public void setTestShort1(short testShort1) {
        this.testShort1 = testShort1;
    }

    public Short getTestShort2() {
        return testShort2;
    }

    public void setTestShort2(Short testShort2) {
        this.testShort2 = testShort2;
    }

    public BigDecimal getTestBigDecimal() {
        return testBigDecimal;
    }

    public void setTestBigDecimal(BigDecimal testBigDecimal) {
        this.testBigDecimal = testBigDecimal;
    }

    public BigInteger getTestBigInteger() {
        return testBigInteger;
    }

    public void setTestBigInteger(BigInteger testBigInteger) {
        this.testBigInteger = testBigInteger;
    }

}
