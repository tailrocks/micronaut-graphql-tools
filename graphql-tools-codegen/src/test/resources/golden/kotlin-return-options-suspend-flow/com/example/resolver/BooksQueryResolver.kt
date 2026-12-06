package com.example.resolver

import com.example.model.Book
import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.resolver.QueryResolver
import javax.`annotation`.processing.Generated
import kotlin.Exception
import kotlin.Int
import kotlin.collections.List
import kotlin.jvm.JvmSuppressWildcards
import kotlin.jvm.Throws

/**
 * The resolver contract of the field Query.books.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface BooksQueryResolver : QueryResolver {
    @JvmSuppressWildcards(suppress = false)
    @Throws(Exception::class)
    public suspend fun books(first: Int?, environment: DataFetchingEnvironment): List<Book>
}
