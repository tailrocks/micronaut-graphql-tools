package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Extra {

    public String getCode() {
        return "x1";
    }

}
