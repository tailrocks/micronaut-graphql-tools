package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "Book")
public class Book {
    public String getId() {
        return "1";
    }

    public String getTitle() {
        return "One";
    }
}
