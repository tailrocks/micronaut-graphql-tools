package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

@Singleton
@GraphQLRootResolver
class Query {
    fun deep(): OrdA? = null

    fun wide(): OrdB? = null

    fun pair(): OrdPair? = null

    fun union(): OrdUnionMarker? = null

    fun node(): OrdNodeMarker? = null
}
