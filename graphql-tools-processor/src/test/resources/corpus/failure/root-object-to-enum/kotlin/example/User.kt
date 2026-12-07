package example

import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
@Introspected
enum class User {
    TEST
}
