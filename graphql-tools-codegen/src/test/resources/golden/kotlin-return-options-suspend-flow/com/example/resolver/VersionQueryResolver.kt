package com.example.resolver

import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.resolver.QueryResolver
import javax.`annotation`.processing.Generated
import kotlin.Exception
import kotlin.Int
import kotlin.jvm.JvmSuppressWildcards
import kotlin.jvm.Throws

/**
 * The resolver contract of the field Query.version.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface VersionQueryResolver : QueryResolver {
    @JvmSuppressWildcards(suppress = false)
    @Throws(Exception::class)
    public suspend fun version(environment: DataFetchingEnvironment): Int
}
