package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.resolver.QueryResolver

@JvmSuppressWildcards
interface QueryContract : QueryResolver {

    @GraphQLSchemaCoordinate("Query.class")
    @JvmSuppressWildcards(suppress = false)
    suspend fun classValue(): String

    @GraphQLSchemaCoordinate("Query.plain")
    fun plainValue(): String

    @GraphQLSchemaCoordinate("Query.names")
    @JvmSuppressWildcards(suppress = false)
    suspend fun nameList(): List<String>

    @GraphQLSchemaCoordinate("Query.inherited")
    @JvmSuppressWildcards(suppress = false)
    suspend fun inheritedValue(): String

    @GraphQLSchemaCoordinate("Query.maybe")
    @JvmSuppressWildcards(suppress = false)
    suspend fun maybeNames(): List<String>?

    @GraphQLSchemaCoordinate("Query.search")
    @JvmSuppressWildcards(suppress = false)
    suspend fun find(term: String): List<String>

    @GraphQLSchemaCoordinate("Query.fallback")
    @JvmSuppressWildcards(suppress = false)
    suspend fun fallbackValue(): String = "fallback"

}
