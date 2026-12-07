package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class SecurityError : PayloadError {
    val code: String = "AUTH"
}
