package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class HelloInput {

    private long testLong1;
    private long testLong2;

    public long getTestLong1() {
        return testLong1;
    }

    public void setTestLong1(long testLong1) {
        this.testLong1 = testLong1;
    }

    public long getTestLong2() {
        return testLong2;
    }

    public void setTestLong2(long testLong2) {
        this.testLong2 = testLong2;
    }

}
