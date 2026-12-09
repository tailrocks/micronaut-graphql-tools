package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.resolver.QueryResolver

@JvmSuppressWildcards
interface C1 : QueryResolver {
    @GraphQLSchemaCoordinate("Query.a")
    @JvmSuppressWildcards(suppress = false)
    suspend fun f(s: String): List<String>

    @GraphQLSchemaCoordinate("Query.b")
    @JvmSuppressWildcards(suppress = false)
    suspend fun f(i: Int): List<String>
}
