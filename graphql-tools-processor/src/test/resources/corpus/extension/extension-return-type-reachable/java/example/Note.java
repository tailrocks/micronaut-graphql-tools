package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Note {
    public String getText() {
        return "text";
    }
}
