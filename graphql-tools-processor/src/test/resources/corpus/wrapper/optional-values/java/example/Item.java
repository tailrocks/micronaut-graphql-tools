package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

import java.util.Optional;

@GraphQLType
public class Item {

    public String getName() {
        return "item";
    }

    public Optional<String> getNote() {
        return Optional.of("a note");
    }

    public Optional<String> getMissingNote() {
        return Optional.empty();
    }

}
