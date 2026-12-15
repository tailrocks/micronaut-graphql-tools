package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Test {


    @GraphQLField
    public String hello(Color color) {
        return color.name();
    }

}
