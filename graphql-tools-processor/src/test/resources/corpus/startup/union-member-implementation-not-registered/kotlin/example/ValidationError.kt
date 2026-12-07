package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class ValidationError : PayloadError {
    val code: Int = 123
}
