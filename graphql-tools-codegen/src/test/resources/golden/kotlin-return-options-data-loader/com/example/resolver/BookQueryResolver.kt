package com.example.resolver

import com.example.model.Book
import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.resolver.QueryResolver
import javax.`annotation`.processing.Generated
import kotlin.String
import kotlin.jvm.JvmSuppressWildcards
import org.dataloader.DataLoader

/**
 * The resolver contract of the field Query.book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface BookQueryResolver : QueryResolver {
    public fun book(
        id: String,
        bookLoader: DataLoader<String, Book>,
        environment: DataFetchingEnvironment,
    ): Book?
}
