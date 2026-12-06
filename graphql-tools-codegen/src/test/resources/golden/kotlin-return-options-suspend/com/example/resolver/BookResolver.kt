package com.example.resolver

import com.example.model.Book
import com.example.model.Review
import io.micronaut.graphql.tools.resolver.TypeResolver
import javax.`annotation`.processing.Generated
import kotlin.Int
import kotlin.String
import kotlin.collections.List
import kotlin.jvm.JvmSuppressWildcards

/**
 * The resolver contract of the type Book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface BookResolver : TypeResolver<Book> {
    @JvmSuppressWildcards(suppress = false)
    public suspend fun reviews(source: Book, first: Int?): List<Review>

    @JvmSuppressWildcards(suppress = false)
    public suspend fun editors(source: Book, first: Int?): List<String?>?

    @JvmSuppressWildcards(suppress = false)
    public suspend fun rating(source: Book, scale: Int): Int?
}
