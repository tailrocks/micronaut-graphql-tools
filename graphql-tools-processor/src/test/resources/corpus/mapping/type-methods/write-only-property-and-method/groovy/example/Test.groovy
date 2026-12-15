package example

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Test {


    private String name

    void setName(String name) {
        this.name = name
    }

    @GraphQLField
    String name(int n) {
        return name + n
    }

}
