package com.example.resolver

import com.example.model.Book
import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.resolver.QueryResolver
import javax.`annotation`.processing.Generated
import kotlin.Exception
import kotlin.String
import kotlin.jvm.JvmSuppressWildcards
import kotlin.jvm.Throws

/**
 * The resolver contract of the field Query.book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface BookQueryResolver : QueryResolver {
    @JvmSuppressWildcards(suppress = false)
    @Throws(Exception::class)
    public suspend fun book(id: String, environment: DataFetchingEnvironment): Book?
}
