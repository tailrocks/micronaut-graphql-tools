package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "ServerError")
public class ServerError implements AuthorError, ShelfError {
    public ServerErrorCode getCode() {
        return ServerErrorCode.INTERNAL;
    }

    public String getMessage() {
        return "server";
    }
}
