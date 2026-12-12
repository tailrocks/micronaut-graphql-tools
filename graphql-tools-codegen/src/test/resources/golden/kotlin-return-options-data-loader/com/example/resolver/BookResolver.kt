package com.example.resolver

import com.example.model.Book
import com.example.model.Review
import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.resolver.TypeResolver
import javax.`annotation`.processing.Generated
import kotlin.Int
import kotlin.Long
import kotlin.String
import kotlin.collections.List
import kotlin.jvm.JvmSuppressWildcards
import org.dataloader.DataLoader

/**
 * The resolver contract of the type Book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface BookResolver : TypeResolver<Book> {
    public fun reviews(
        source: Book,
        first: Int?,
        reviewLoader: DataLoader<Long, Review>,
        environment: DataFetchingEnvironment,
    ): List<Review>

    public fun editors(
        source: Book,
        first: Int?,
        environment: DataFetchingEnvironment,
    ): List<String?>?

    public fun rating(
        source: Book,
        scale: Int,
        environment: DataFetchingEnvironment,
    ): Int?
}
