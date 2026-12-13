package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "Delta")
public class DeltaModel implements NamedResult {

    public String getTitle() {
        return "delta";
    }

}
