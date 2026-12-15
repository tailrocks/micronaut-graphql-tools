package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Test {


    private String name;

    public void setName(String name) {
        this.name = name;
    }

    @GraphQLField
    public String name(int n) {
        return name + n;
    }

}
