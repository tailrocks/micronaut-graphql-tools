package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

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
}
