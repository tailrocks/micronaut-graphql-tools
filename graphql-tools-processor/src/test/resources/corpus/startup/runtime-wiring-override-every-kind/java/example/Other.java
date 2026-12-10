package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "Other")
public class Other implements Payload {

    public Integer getCode() {
        return 1;
    }

}
