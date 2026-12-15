package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Test {

    @GraphQLField
    public String hello(HelloInput input) {
        return "testLong1=" + input.getTestLong1() + " testLong2=" + input.getTestLong2();
    }

}
