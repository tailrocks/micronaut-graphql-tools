package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "TextSection")
public class TextSection implements Section {
    private final String id;

    public TextSection(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public String getTitle() {
        return "Notes";
    }

    public String getText() {
        return "Some text";
    }
}
