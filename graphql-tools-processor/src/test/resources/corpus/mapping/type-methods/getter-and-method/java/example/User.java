package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class User {

    public String getUsername() {
        return "test";
    }

    @GraphQLField
    public String username() {
        return "test";
    }

}
