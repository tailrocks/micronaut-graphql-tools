package example

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Test {


    String getHello() {
        return "hello"
    }

    @GraphQLField
    String hello(int n) {
        return "hello" + n
    }

}
