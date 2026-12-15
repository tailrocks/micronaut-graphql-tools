package example

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Test {


    @GraphQLField
    fun hello(input: HelloInput): String = input.text

}
