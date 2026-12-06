package com.example.resolver

import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.resolver.QueryResolver
import javax.`annotation`.processing.Generated
import kotlin.Exception
import kotlin.String
import kotlin.jvm.JvmSuppressWildcards
import kotlin.jvm.Throws

/**
 * The resolver contract of the field Query.note.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface NoteQueryResolver : QueryResolver {
    @JvmSuppressWildcards(suppress = false)
    @Throws(Exception::class)
    public suspend fun note(environment: DataFetchingEnvironment): String?
}
