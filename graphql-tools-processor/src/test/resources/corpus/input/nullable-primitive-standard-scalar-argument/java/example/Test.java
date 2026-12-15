package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Test {

    @GraphQLField
    public String hello(int testInt1, int testInt2) {
        return "testInt1=" + testInt1 + " testInt2=" + testInt2;
    }

}
