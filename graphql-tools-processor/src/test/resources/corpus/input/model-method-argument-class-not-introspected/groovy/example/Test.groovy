package example

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Test {


    @GraphQLField
    String hello(HelloInput input) {
        return input.text
    }

}
