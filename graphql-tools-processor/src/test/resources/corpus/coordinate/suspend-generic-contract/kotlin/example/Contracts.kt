package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.resolver.QueryResolver

@JvmSuppressWildcards
interface GenericContract<T> : QueryResolver {

    @GraphQLSchemaCoordinate("Query.gen")
    @JvmSuppressWildcards(suppress = false)
    suspend fun gen(x: T): List<String>

    @GraphQLSchemaCoordinate("Query.boxed")
    @JvmSuppressWildcards(suppress = false)
    suspend fun boxed(): T

}

@JvmSuppressWildcards
interface PlainContract : QueryResolver {

    @GraphQLSchemaCoordinate("Query.sup")
    @JvmSuppressWildcards(suppress = false)
    suspend fun sup(): List<String>

}
