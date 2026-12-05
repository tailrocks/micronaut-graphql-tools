package com.example.model

import io.micronaut.core.`annotation`.Introspected
import io.micronaut.core.`annotation`.TypeHint
import javax.`annotation`.processing.Generated
import kotlin.Deprecated
import kotlin.Int
import kotlin.String

/**
 * @property old Deprecated: Use name.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
@TypeHint(value = [Int::class, Long::class, Boolean::class, Array<String>::class, IntArray::class, Array<Array<java.lang.String>>::class])
public data class Item(
    override val id: String,
    public val name: String?,
    @Deprecated("Use name.")
    public val old: Int?,
) : Node
