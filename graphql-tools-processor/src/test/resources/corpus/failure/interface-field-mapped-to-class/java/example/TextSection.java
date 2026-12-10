package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "TextSection")
public class TextSection implements Section {
    @Override
    public String getId() {
        return "notes";
    }

    @Override
    public String getTitle() {
        return "Notes";
    }

    public String getText() {
        return "Some text";
    }
}
