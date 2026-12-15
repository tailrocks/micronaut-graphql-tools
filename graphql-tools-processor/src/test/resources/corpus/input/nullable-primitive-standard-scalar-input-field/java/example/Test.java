package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Test {

    @GraphQLField
    public String hello(HelloInput input) {
        return "testInt1=" + input.getTestInt1() + " testInt2=" + input.getTestInt2();
    }

}
