package com.example.resolver

import com.example.model.Book
import com.example.model.Review
import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.resolver.TypeResolver
import javax.`annotation`.processing.Generated
import kotlin.Exception
import kotlin.Int
import kotlin.String
import kotlin.collections.List
import kotlin.jvm.JvmSuppressWildcards
import kotlin.jvm.Throws

/**
 * The resolver contract of the type Book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface BookResolver : TypeResolver<Book> {
    @JvmSuppressWildcards(suppress = false)
    @Throws(Exception::class)
    public suspend fun reviews(
        source: Book,
        first: Int?,
        environment: DataFetchingEnvironment,
    ): List<Review>

    @JvmSuppressWildcards(suppress = false)
    @Throws(Exception::class)
    public suspend fun editors(
        source: Book,
        first: Int?,
        environment: DataFetchingEnvironment,
    ): List<String?>?

    @JvmSuppressWildcards(suppress = false)
    @Throws(Exception::class)
    public suspend fun rating(
        source: Book,
        scale: Int,
        environment: DataFetchingEnvironment,
    ): Int?
}
