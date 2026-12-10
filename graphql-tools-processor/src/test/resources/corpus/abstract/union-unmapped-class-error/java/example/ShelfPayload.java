package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "ShelfPayload")
public class ShelfPayload {
    public ShelfError getError() {
        return new UnknownError();
    }
}
