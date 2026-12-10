package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "MediaSection")
public class MediaSection implements Section {
    @Override
    public String getId() {
        return "cover";
    }

    @Override
    public String getTitle() {
        return "Cover";
    }

    public String getUrl() {
        return "https://example.com/c.png";
    }
}
