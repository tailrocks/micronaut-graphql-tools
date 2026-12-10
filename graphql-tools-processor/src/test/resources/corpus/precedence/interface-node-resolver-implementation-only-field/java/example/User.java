package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "User")
public class User implements Node {

    public String getId() {
        return "7";
    }

    public String getName() {
        return "ann";
    }

}
