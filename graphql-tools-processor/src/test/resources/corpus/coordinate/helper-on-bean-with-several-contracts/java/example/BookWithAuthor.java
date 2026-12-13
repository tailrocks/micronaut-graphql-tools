package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class BookWithAuthor {

    private final String id;
    private final String title;
    private final Author author;

    public BookWithAuthor(String id, String title, Author author) {
        this.id = id;
        this.title = title;
        this.author = author;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public Author getAuthor() {
        return author;
    }

}
