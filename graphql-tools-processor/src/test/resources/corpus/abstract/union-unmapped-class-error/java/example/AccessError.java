package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "AccessError")
public class AccessError implements AuthorError {
    public AccessErrorCode getCode() {
        return AccessErrorCode.DENIED;
    }

    public String getMessage() {
        return "access";
    }
}
