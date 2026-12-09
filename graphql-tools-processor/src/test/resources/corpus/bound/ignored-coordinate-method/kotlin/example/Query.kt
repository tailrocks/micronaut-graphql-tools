package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate

@Singleton
@GraphQLRootResolver
open class Query {

    open fun hello(): String = "hi"

    @GraphQLIgnore
    @GraphQLSchemaCoordinate("Query.other")
    open fun other(): String = "other"

}
