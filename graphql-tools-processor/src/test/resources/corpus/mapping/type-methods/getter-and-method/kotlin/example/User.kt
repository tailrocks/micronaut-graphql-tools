package example

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class User {

    fun getUsername(): String = "test"

    @GraphQLField
    fun username(): String = "test"

}
