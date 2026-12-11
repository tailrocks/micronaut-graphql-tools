package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Item {

    private final String name;

    public Item(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

}
