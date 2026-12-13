package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "schema")
public class SchemaType {

    public String getA() {
        return "a";
    }

}
