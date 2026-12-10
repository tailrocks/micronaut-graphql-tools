package com.example.resolver

import com.example.model.Doc
import com.example.model.Filter
import com.example.model.Lookup
import com.example.model.Pick
import io.micronaut.graphql.tools.resolver.QueryResolver
import javax.`annotation`.processing.Generated
import kotlin.collections.List
import kotlin.jvm.JvmSuppressWildcards

/**
 * The resolver contract of the field Query.search.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface SearchQueryResolver : QueryResolver {
    public fun search(
        lookup: Lookup?,
        pick: Pick?,
        filter: Filter?,
    ): List<Doc?>?
}
