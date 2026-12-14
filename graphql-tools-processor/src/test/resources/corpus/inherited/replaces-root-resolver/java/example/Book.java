package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Book {

    private final String id;

    public Book(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

}
