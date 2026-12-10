package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class TextSection implements Section {

    @Override
    public String getTitle() {
        return "Notes";
    }

    public Extra getExtra() {
        return new Extra();
    }

}
