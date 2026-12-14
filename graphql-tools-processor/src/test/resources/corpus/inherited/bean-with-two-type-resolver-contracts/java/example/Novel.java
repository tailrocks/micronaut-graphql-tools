package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Novel {

    private final String title;
    private final Writer author;

    public Novel(String title, Writer author) {
        this.title = title;
        this.author = author;
    }

    public String getTitle() {
        return title;
    }

    public Writer getAuthor() {
        return author;
    }

}
