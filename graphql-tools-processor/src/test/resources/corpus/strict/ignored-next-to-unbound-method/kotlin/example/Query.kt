package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

@Singleton
@GraphQLRootResolver
open class Query {

    open fun hello(): String = "world"

    @GraphQLIgnore
    open fun helper(value: String): String = value

    open fun stray(value: String): String = value

}
