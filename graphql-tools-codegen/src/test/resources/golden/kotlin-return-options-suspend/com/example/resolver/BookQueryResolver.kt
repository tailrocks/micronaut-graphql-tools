package com.example.resolver

import com.example.model.Book
import io.micronaut.graphql.tools.resolver.QueryResolver
import javax.`annotation`.processing.Generated
import kotlin.String
import kotlin.jvm.JvmSuppressWildcards

/**
 * The resolver contract of the field Query.book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface BookQueryResolver : QueryResolver {
    @JvmSuppressWildcards(suppress = false)
    public suspend fun book(id: String): Book?
}
