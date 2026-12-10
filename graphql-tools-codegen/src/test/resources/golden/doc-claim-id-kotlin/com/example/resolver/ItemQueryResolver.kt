package com.example.resolver

import com.example.model.Item
import io.micronaut.graphql.tools.resolver.QueryResolver
import java.util.UUID
import javax.`annotation`.processing.Generated
import kotlin.jvm.JvmSuppressWildcards

/**
 * The resolver contract of the field Query.item.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@JvmSuppressWildcards
public interface ItemQueryResolver : QueryResolver {
    public fun item(key: UUID): Item?
}
