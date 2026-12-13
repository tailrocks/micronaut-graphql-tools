package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Xi implements OpenResult {

    public String getTitle() {
        return "xi";
    }

}
