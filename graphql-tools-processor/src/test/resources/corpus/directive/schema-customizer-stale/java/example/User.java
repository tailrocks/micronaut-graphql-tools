package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "User")
public class User {

    public String getEmail() {
        return "me@example.com";
    }

}
