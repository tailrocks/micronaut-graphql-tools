package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Test {


    @GraphQLField
    public String hello(HelloInput input, int n) {
        return input.getText() + n;
    }

}
