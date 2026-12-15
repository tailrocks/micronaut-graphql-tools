package example

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Test {


    val hello: String = "hello"

    @GraphQLField
    fun hello(n: Int): String = "hello" + n

}
