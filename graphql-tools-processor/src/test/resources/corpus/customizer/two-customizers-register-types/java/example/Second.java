package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Second implements Result {

    public String getName() {
        return "two";
    }

}
