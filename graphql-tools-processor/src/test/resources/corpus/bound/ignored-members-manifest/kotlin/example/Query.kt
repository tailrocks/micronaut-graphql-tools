package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

@Singleton
@GraphQLRootResolver
open class Query {

    open fun item(): Item = Item()

    open fun level(): Level = Level.HIGH

    open fun describe(filter: Filter): String = filter.text

    @GraphQLIgnore
    open fun helper(value: String): String = value

}
