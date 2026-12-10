package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(value = Node.class, name = "User")
public class User implements Node {

    public String getId() {
        return "7";
    }

}
