package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Test {

    @GraphQLField
    public String hello(long testLong1, long testLong2) {
        return "testLong1=" + testLong1 + " testLong2=" + testLong2;
    }

}
