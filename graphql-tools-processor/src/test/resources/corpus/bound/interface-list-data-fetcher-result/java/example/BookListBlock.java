package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

import java.util.List;

@GraphQLType(name = "BookListBlock")
public class BookListBlock implements Block {
    @Override
    public String getId() {
        return "bestsellers";
    }

    @Override
    public BlockKind getKind() {
        return BlockKind.BOOKS;
    }

    public String getTitle() {
        return "Bestsellers";
    }

    public List<Book> getBooks() {
        return List.of(new Book());
    }
}
