package com.example.resolver

import com.example.model.Doc
import io.micronaut.graphql.tools.resolver.QueryResolver
import javax.`annotation`.processing.Generated
import kotlin.jvm.JvmSuppressWildcards

/**
 * The resolver contract of the field Query.doc.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface DocQueryResolver : QueryResolver {
    public fun doc(): Doc?
}
