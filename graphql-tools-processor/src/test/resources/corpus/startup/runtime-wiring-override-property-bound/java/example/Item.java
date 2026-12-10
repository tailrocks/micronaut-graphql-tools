package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "Item")
public class Item implements Payload {

    public String getName() {
        return "item";
    }

}
