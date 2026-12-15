package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Test {


    public String getHello() {
        return "hello";
    }

    @GraphQLField
    public String hello(int n) {
        return "hello" + n;
    }

}
