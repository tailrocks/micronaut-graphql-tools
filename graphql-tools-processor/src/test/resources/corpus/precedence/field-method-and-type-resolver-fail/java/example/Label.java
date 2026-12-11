package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Label {

    @GraphQLField
    public String text(Boolean upper) {
        return upper ? "TEXT" : "text";
    }

}
