package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Omicron implements OpenResult {

    public String getTitle() {
        return "omicron";
    }

}
