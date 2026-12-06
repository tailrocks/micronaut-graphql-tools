package com.example.resolver

import io.micronaut.graphql.tools.resolver.QueryResolver
import javax.`annotation`.processing.Generated
import kotlin.Int
import kotlin.jvm.JvmSuppressWildcards

/**
 * The resolver contract of the field Query.version.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface VersionQueryResolver : QueryResolver {
    @JvmSuppressWildcards(suppress = false)
    public suspend fun version(): Int
}
