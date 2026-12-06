package com.example.resolver

import com.example.model.Book
import io.micronaut.graphql.tools.resolver.QueryResolver
import javax.`annotation`.processing.Generated
import kotlin.Int
import kotlin.collections.List
import kotlin.jvm.JvmSuppressWildcards

/**
 * The resolver contract of the field Query.books.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface BooksQueryResolver : QueryResolver {
    @JvmSuppressWildcards(suppress = false)
    public suspend fun books(first: Int?): List<Book>
}
