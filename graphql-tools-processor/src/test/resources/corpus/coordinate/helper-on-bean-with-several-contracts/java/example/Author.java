package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Author {

    private final String name;

    public Author(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

}
