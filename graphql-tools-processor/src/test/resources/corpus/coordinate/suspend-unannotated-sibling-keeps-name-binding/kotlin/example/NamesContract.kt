package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.resolver.QueryResolver

@JvmSuppressWildcards
interface NamesContract : QueryResolver {

    @GraphQLSchemaCoordinate("Query.names")
    @JvmSuppressWildcards(suppress = false)
    suspend fun names(): List<String>

    @JvmSuppressWildcards(suppress = false)
    suspend fun extra(): List<String>

}
