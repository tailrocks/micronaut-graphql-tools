package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.resolver.QueryResolver

@JvmSuppressWildcards
interface D1 : QueryResolver {
    @GraphQLSchemaCoordinate("Query.g")
    @JvmSuppressWildcards(suppress = false)
    suspend fun gv(): List<String>
}

@JvmSuppressWildcards
interface D2 : QueryResolver {
    @GraphQLSchemaCoordinate("Query.g")
    @JvmSuppressWildcards(suppress = false)
    suspend fun gv(): List<String>
}
