package com.example.resolver

import com.example.model.Entry
import io.micronaut.graphql.tools.resolver.QueryResolver
import javax.`annotation`.processing.Generated
import kotlin.jvm.JvmSuppressWildcards

/**
 * The resolver contract of the field Query.entry.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface EntryQueryResolver : QueryResolver {
    public fun entry(): Entry?
}
