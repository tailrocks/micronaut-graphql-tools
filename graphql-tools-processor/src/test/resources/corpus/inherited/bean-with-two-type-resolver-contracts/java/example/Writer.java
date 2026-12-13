package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Writer {

    private final String name;

    public Writer(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

}
